package io.kosh.auth;

import io.kosh.common.ApiException;
import io.kosh.common.Hashing;
import io.kosh.common.KoshProperties;
import io.kosh.ledger.LedgerService;
import io.kosh.merchant.Merchant;
import io.kosh.merchant.MerchantRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Locale;
import java.util.Optional;

@Service
public class AuthService {

    private static final Logger log = LoggerFactory.getLogger(AuthService.class);
    private static final SecureRandom RANDOM = new SecureRandom();

    private final UserRepository users;
    private final MerchantRepository merchants;
    private final PasswordResetTokenRepository resetTokens;
    private final LedgerService ledger;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwt;
    private final KoshProperties props;
    /** Compared against when the email is unknown, so login takes the same time either way. */
    private final String dummyHash;

    public AuthService(UserRepository users, MerchantRepository merchants,
                       PasswordResetTokenRepository resetTokens, LedgerService ledger,
                       PasswordEncoder passwordEncoder, JwtService jwt, KoshProperties props) {
        this.users = users;
        this.merchants = merchants;
        this.resetTokens = resetTokens;
        this.ledger = ledger;
        this.passwordEncoder = passwordEncoder;
        this.jwt = jwt;
        this.props = props;
        this.dummyHash = passwordEncoder.encode("not-a-real-password");
    }

    public record SignupResult(String token, User user, Merchant merchant) {}

    /** One sign-up creates the merchant, its first user and its ledger accounts, atomically. */
    @Transactional
    public SignupResult signup(String businessName, String email, String password) {
        String normalized = normalize(email);
        if (users.existsByEmail(normalized)) {
            throw ApiException.conflict("EMAIL_TAKEN", "An account with this email already exists");
        }
        Merchant merchant = merchants.save(new Merchant(businessName.trim(), Merchant.DEFAULT_COMMISSION_BPS));
        User user = users.save(new User(normalized, passwordEncoder.encode(password), Role.MERCHANT, merchant.getId()));
        ledger.openMerchantAccounts(merchant.getId());
        return new SignupResult(jwt.issue(user), user, merchant);
    }

    @Transactional(readOnly = true)
    public String login(String email, String password) {
        Optional<User> user = users.findByEmail(normalize(email));
        String hash = user.map(User::getPasswordHash).orElse(dummyHash);
        boolean matches = passwordEncoder.matches(password, hash);
        if (user.isEmpty() || !matches) {
            throw ApiException.unauthorized("Invalid email or password");
        }
        return jwt.issue(user.get());
    }

    /**
     * Always succeeds from the caller's point of view, so the endpoint cannot be used to
     * find out which emails have accounts. Kosh has no email sender yet, so in dev the token
     * is written to the log.
     */
    @Transactional
    public void requestPasswordReset(String email) {
        users.findByEmail(normalize(email)).ifPresent(user -> {
            byte[] raw = new byte[32];
            RANDOM.nextBytes(raw);
            String token = Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
            Instant expires = Instant.now().plus(Duration.ofMinutes(props.passwordReset().ttlMinutes()));
            resetTokens.save(new PasswordResetToken(user.getId(), Hashing.sha256Hex(token), expires));
            if (props.passwordReset().logToken()) {
                log.info("[dev] password reset token for {}: {}", user.getEmail(), token);
            }
        });
    }

    @Transactional
    public void confirmPasswordReset(String token, String newPassword) {
        Instant now = Instant.now();
        PasswordResetToken reset = resetTokens.findByTokenHash(Hashing.sha256Hex(token))
                .filter(t -> t.isUsable(now))
                .orElseThrow(() -> ApiException.badRequest("INVALID_RESET_TOKEN", "Reset token is invalid or expired"));
        User user = users.findById(reset.getUserId()).orElseThrow();
        user.changePassword(passwordEncoder.encode(newPassword));
        reset.markUsed(now);
    }

    /** Creates the first ADMIN on startup if configured and not already present. */
    @Transactional
    public void ensureAdmin(String email, String password) {
        String normalized = normalize(email);
        if (!users.existsByEmail(normalized)) {
            users.save(new User(normalized, passwordEncoder.encode(password), Role.ADMIN, null));
            log.info("Created bootstrap admin {}", normalized);
        }
    }

    private static String normalize(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }
}
