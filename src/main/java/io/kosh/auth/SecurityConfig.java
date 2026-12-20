package io.kosh.auth;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import io.kosh.apikey.ApiKeyFilter;
import io.kosh.apikey.ApiKeyService;
import io.kosh.ratelimit.RateLimitFilter;
import io.kosh.ratelimit.RateLimiter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.security.oauth2.server.resource.web.BearerTokenResolver;
import org.springframework.security.oauth2.server.resource.web.DefaultBearerTokenResolver;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import io.kosh.common.KoshProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.web.SecurityFilterChain;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.List;

@Configuration
public class SecurityConfig {

    @Bean
    SecurityFilterChain api(HttpSecurity http, ApiKeyService apiKeys, RateLimiter rateLimiter, KoshProperties props,
                            MeterRegistry metrics) throws Exception {
        // Created here, not as @Beans, so Spring Boot doesn't also register them as plain servlet filters
        http.addFilterBefore(new ApiKeyFilter(apiKeys), BearerTokenAuthenticationFilter.class);
        http.addFilterAfter(new RateLimitFilter(rateLimiter, props, metrics), BearerTokenAuthenticationFilter.class);
        boolean publicMetrics = props.metrics().publicEndpoint();
        http
            .csrf(csrf -> csrf.disable())                 // stateless bearer-token API, no cookies
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(auth -> auth
                .requestMatchers(HttpMethod.POST, "/v1/auth/**").permitAll()
                .requestMatchers("/actuator/health/**", "/actuator/info").permitAll()
                .requestMatchers("/actuator/prometheus").access((authn, ctx) -> new org.springframework.security.authorization.AuthorizationDecision(
                        publicMetrics || authn.get().getAuthorities().stream().anyMatch(a ->
                                a.getAuthority().equals("ROLE_OPS") || a.getAuthority().equals("ROLE_ADMIN"))))
                .requestMatchers("/actuator/**").hasAnyRole(Role.OPS.name(), Role.ADMIN.name())
                .requestMatchers("/v1/ops/**").hasAnyRole(Role.OPS.name(), Role.ADMIN.name())
                .requestMatchers("/v1/me", "/v1/fx-rates").authenticated()
                .requestMatchers("/v1/**").hasRole(Role.MERCHANT.name())
                // Everything else is the website (static files built from /web)
                .anyRequest().permitAll())
            .oauth2ResourceServer(rs -> rs
                .bearerTokenResolver(jwtOnlyResolver())
                .jwt(jwt -> jwt.jwtAuthenticationConverter(roleConverter())));
        return http.build();
    }

    /** API keys (sk_...) are handled by ApiKeyFilter; only JWTs go to the resource server. */
    private static BearerTokenResolver jwtOnlyResolver() {
        DefaultBearerTokenResolver d = new DefaultBearerTokenResolver();
        return req -> {
            String token = d.resolve(req);
            return token == null || token.startsWith("sk_") ? null : token;
        };
    }

    /** Maps the "role" claim to a Spring authority, e.g. MERCHANT -> ROLE_MERCHANT. */
    private JwtAuthenticationConverter roleConverter() {
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(jwt -> {
            String role = jwt.getClaimAsString(JwtService.CLAIM_ROLE);
            return role == null ? List.of() : List.of(new SimpleGrantedAuthority("ROLE_" + role));
        });
        return converter;
    }

    @Bean
    SecretKey jwtKey(KoshProperties props) {
        byte[] bytes = props.jwt().secret().getBytes(StandardCharsets.UTF_8);
        if (bytes.length < 32) {
            throw new IllegalStateException("kosh.jwt.secret must be at least 32 bytes for HS256");
        }
        return new SecretKeySpec(bytes, "HmacSHA256");
    }

    @Bean
    JwtEncoder jwtEncoder(SecretKey key) {
        return new NimbusJwtEncoder(new ImmutableSecret<>(key));
    }

    @Bean
    JwtDecoder jwtDecoder(SecretKey key) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(key).macAlgorithm(MacAlgorithm.HS256).build();
        decoder.setJwtValidator(JwtValidators.createDefaultWithIssuer(JwtService.ISSUER));
        return decoder;
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }
}
