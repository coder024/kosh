package io.kosh.auth;

import io.kosh.apikey.ApiKeyAuthentication;
import io.kosh.common.ApiException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Reads the caller's identity from the verified JWT or API key. Every merchant-scoped query
 * takes merchantId() from here, never from the request, which is what keeps tenants apart.
 */
@Component
public class CurrentUser {

    public UUID merchantId() {
        Authentication auth = auth();
        if (auth instanceof ApiKeyAuthentication k) return k.getPrincipal().merchantId();
        String claim = jwt(auth).getClaimAsString(JwtService.CLAIM_MERCHANT);
        if (claim == null) {
            throw ApiException.unauthorized("Token is not scoped to a merchant");
        }
        return UUID.fromString(claim);
    }

    public UUID userId() {
        Authentication auth = auth();
        if (auth instanceof ApiKeyAuthentication) {
            throw ApiException.unauthorized("This endpoint needs a dashboard login, not an API key");
        }
        return UUID.fromString(jwt(auth).getSubject());
    }

    public boolean isApiKey() {
        return auth() instanceof ApiKeyAuthentication;
    }

    /** Who to charge a rate-limit token to: the merchant, however they signed in. */
    public static String rateLimitSubject(Authentication auth) {
        if (auth instanceof ApiKeyAuthentication k) return "m:" + k.getPrincipal().merchantId();
        if (auth != null && auth.getPrincipal() instanceof Jwt jwt) {
            String m = jwt.getClaimAsString(JwtService.CLAIM_MERCHANT);
            return m != null ? "m:" + m : "u:" + jwt.getSubject();
        }
        return null;
    }

    private static Authentication auth() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null) throw ApiException.unauthorized("Not authenticated");
        return auth;
    }

    private static Jwt jwt(Authentication auth) {
        if (!(auth.getPrincipal() instanceof Jwt jwt)) throw ApiException.unauthorized("Not authenticated");
        return jwt;
    }
}
