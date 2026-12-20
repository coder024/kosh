package io.kosh.apikey;

import io.kosh.auth.CurrentUser;
import io.kosh.common.ApiException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
public class ApiKeyController {

    private final ApiKeyService keys;
    private final CurrentUser currentUser;

    public ApiKeyController(ApiKeyService keys, CurrentUser currentUser) {
        this.keys = keys;
        this.currentUser = currentUser;
    }

    public record CreateKey(@NotBlank @Size(max = 100) String name) {}

    @PostMapping("/v1/api-keys")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiKeyService.Created create(@Valid @RequestBody CreateKey body) {
        requireLogin();
        return keys.create(currentUser.merchantId(), currentUser.userId(), body.name().strip());
    }

    @GetMapping("/v1/api-keys")
    public List<ApiKeyService.ApiKey> list() {
        return keys.list(currentUser.merchantId());
    }

    @DeleteMapping("/v1/api-keys/{id}")
    public ApiKeyService.ApiKey revoke(@PathVariable UUID id) {
        requireLogin();
        return keys.revoke(currentUser.merchantId(), id);
    }

    /** A leaked key must not be able to mint more keys or revoke the merchant's other keys. */
    private void requireLogin() {
        if (currentUser.isApiKey()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "LOGIN_REQUIRED", "Manage API keys from the dashboard, not with an API key");
        }
    }
}
