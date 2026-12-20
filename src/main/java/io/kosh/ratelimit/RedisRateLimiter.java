package io.kosh.ratelimit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;

import java.util.List;

/**
 * Token buckets in Redis, shared by every Kosh instance. The whole read-refill-take step is
 * one Lua script, so it is atomic, and it reads the clock from Redis (TIME) so instances
 * with drifting clocks still agree.
 *
 * If Redis is unreachable the request is ALLOWED: losing rate limiting for a few seconds is
 * better than refusing every payment. See docs/decisions/0013-api-keys-and-rate-limits.md.
 */
public class RedisRateLimiter implements RateLimiter {

    private static final Logger log = LoggerFactory.getLogger(RedisRateLimiter.class);

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static final DefaultRedisScript<List> SCRIPT = new DefaultRedisScript<>("""
            local cap = tonumber(ARGV[1])
            local perMs = cap / 60000
            local t = redis.call('TIME')
            local now = tonumber(t[1]) * 1000 + math.floor(tonumber(t[2]) / 1000)
            local b = redis.call('HMGET', KEYS[1], 'tokens', 'ts')
            local tokens = tonumber(b[1])
            local ts = tonumber(b[2])
            if tokens == nil then tokens = cap; ts = now end
            tokens = math.min(cap, tokens + (now - ts) * perMs)
            local allowed = 0
            local retry = 0
            if tokens >= 1 then
              tokens = tokens - 1
              allowed = 1
            else
              retry = math.ceil((1 - tokens) / perMs / 1000)
            end
            redis.call('HSET', KEYS[1], 'tokens', tostring(tokens), 'ts', tostring(now))
            redis.call('PEXPIRE', KEYS[1], 120000)
            return {allowed, math.floor(tokens), retry}
            """, List.class);

    private final StringRedisTemplate redis;

    public RedisRateLimiter(StringRedisTemplate redis) {
        this.redis = redis;
    }

    @Override
    @SuppressWarnings("unchecked")
    public Decision tryConsume(String key, int perMinute) {
        try {
            List<Long> r = redis.execute(SCRIPT, List.of("kosh:rl:" + key + ":" + perMinute), String.valueOf(perMinute));
            return new Decision(r.get(0) == 1L, r.get(1), r.get(2));
        } catch (RuntimeException e) {
            log.warn("Redis rate limiter unavailable, allowing request: {}", e.getMessage());
            return new Decision(true, -1, 0);
        }
    }

    @Override
    public String name() {
        return "redis";
    }
}
