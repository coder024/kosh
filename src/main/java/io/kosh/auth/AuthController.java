package io.kosh.auth;

import io.kosh.merchant.Merchant;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/v1/auth")
public class AuthController {

    private final AuthService auth;
    private final JwtService jwt;

    public AuthController(AuthService auth, JwtService jwt) {
        this.auth = auth;
        this.jwt = jwt;
    }

    public record SignupRequest(
            @NotBlank @Size(max = 200) String businessName,
            @NotBlank @Email @Size(max = 320) String email,
            @NotBlank @Size(min = 10, max = 72, message = "must be 10 to 72 characters") String password) {}

    public record LoginRequest(@NotBlank String email, @NotBlank String password) {}

    public record ResetRequest(@NotBlank @Email String email) {}

    public record ResetConfirm(
            @NotBlank String token,
            @NotBlank @Size(min = 10, max = 72, message = "must be 10 to 72 characters") String newPassword) {}

    public record TokenResponse(String accessToken, String tokenType, long expiresIn) {}

    public record SignupResponse(UUID merchantId, String businessName, int commissionBps, UUID userId,
                                 TokenResponse token) {}

    @PostMapping("/signup")
    @ResponseStatus(HttpStatus.CREATED)
    public SignupResponse signup(@Valid @RequestBody SignupRequest req) {
        AuthService.SignupResult r = auth.signup(req.businessName(), req.email(), req.password());
        Merchant m = r.merchant();
        return new SignupResponse(m.getId(), m.getName(), m.getCommissionBps(), r.user().getId(), token(r.token()));
    }

    @PostMapping("/login")
    public TokenResponse login(@Valid @RequestBody LoginRequest req) {
        return token(auth.login(req.email(), req.password()));
    }

    @PostMapping("/password-reset/request")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public void requestReset(@Valid @RequestBody ResetRequest req) {
        auth.requestPasswordReset(req.email());
    }

    @PostMapping("/password-reset/confirm")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void confirmReset(@Valid @RequestBody ResetConfirm req) {
        auth.confirmPasswordReset(req.token(), req.newPassword());
    }

    private TokenResponse token(String value) {
        return new TokenResponse(value, "Bearer", jwt.ttlSeconds());
    }
}
