package io.kosh.apikey;

import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import java.util.List;

public class ApiKeyAuthentication extends AbstractAuthenticationToken {

    private final ApiKeyService.Principal principal;

    public ApiKeyAuthentication(ApiKeyService.Principal principal) {
        super(List.of(new SimpleGrantedAuthority("ROLE_MERCHANT")));
        this.principal = principal;
        setAuthenticated(true);
    }

    @Override
    public Object getCredentials() {
        return "";
    }

    @Override
    public ApiKeyService.Principal getPrincipal() {
        return principal;
    }
}
