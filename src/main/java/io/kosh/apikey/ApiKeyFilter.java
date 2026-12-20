package io.kosh.apikey;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * Accepts "Authorization: Bearer sk_test_..." or "X-Api-Key: sk_test_...". JWTs are left to
 * the OAuth2 resource server. A key that is wrong or revoked is a 401, not a fall-through.
 */
public class ApiKeyFilter extends OncePerRequestFilter {

    private final ApiKeyService keys;

    public ApiKeyFilter(ApiKeyService keys) {
        this.keys = keys;
    }

    static String presentedKey(HttpServletRequest req) {
        String header = req.getHeader("X-Api-Key");
        if (header != null) return header.strip();
        String auth = req.getHeader("Authorization");
        if (auth != null && auth.regionMatches(true, 0, "Bearer ", 0, 7)) {
            String token = auth.substring(7).strip();
            if (token.startsWith("sk_")) return token;
        }
        return null;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {
        String key = presentedKey(req);
        if (key != null) {
            var principal = keys.authenticate(key);
            if (principal.isEmpty()) {
                res.setStatus(401);
                res.setContentType("application/problem+json");
                res.getWriter().write("{\"type\":\"about:blank\",\"title\":\"Unauthorized\",\"status\":401,"
                        + "\"detail\":\"API key is invalid or revoked\",\"code\":\"INVALID_API_KEY\"}");
                return;
            }
            SecurityContextHolder.getContext().setAuthentication(new ApiKeyAuthentication(principal.get()));
        }
        chain.doFilter(req, res);
    }
}
