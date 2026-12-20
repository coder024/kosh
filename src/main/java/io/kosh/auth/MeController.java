package io.kosh.auth;

import io.kosh.common.ApiException;
import io.kosh.merchant.MerchantRepository;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** Who am I? Used by the dashboard header, the developer portal and API clients checking their key. */
@RestController
public class MeController {

    private final CurrentUser currentUser;
    private final UserRepository users;
    private final MerchantRepository merchants;

    public MeController(CurrentUser currentUser, UserRepository users, MerchantRepository merchants) {
        this.currentUser = currentUser;
        this.users = users;
        this.merchants = merchants;
    }

    public record MerchantView(UUID id, String name, int commissionBps) {}

    /** authenticatedWith is "password" (dashboard login) or "api_key". */
    public record Me(UUID userId, String email, Role role, MerchantView merchant, String authenticatedWith) {}

    @GetMapping("/v1/me")
    public Me me() {
        if (currentUser.isApiKey()) {
            return new Me(null, null, Role.MERCHANT, merchant(currentUser.merchantId()), "api_key");
        }
        User user = users.findById(currentUser.userId()).orElseThrow(() -> ApiException.unauthorized("Unknown user"));
        return new Me(user.getId(), user.getEmail(), user.getRole(),
                user.getMerchantId() == null ? null : merchant(user.getMerchantId()), "password");
    }

    private MerchantView merchant(UUID id) {
        return merchants.findById(id).map(m -> new MerchantView(m.getId(), m.getName(), m.getCommissionBps())).orElse(null);
    }
}
