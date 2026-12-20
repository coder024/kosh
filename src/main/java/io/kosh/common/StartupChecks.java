package io.kosh.common;

import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Catches settings that are fine on a laptop and dangerous anywhere else.
 * With KOSH_ENV=production these stop the app from starting; otherwise they are logged as warnings.
 */
@Component
public class StartupChecks {

    private static final Logger log = LoggerFactory.getLogger(StartupChecks.class);

    private final KoshProperties props;
    private final String environment;
    private final String dbPassword;

    public StartupChecks(KoshProperties props,
                         @Value("${KOSH_ENV:development}") String environment,
                         @Value("${spring.datasource.password:}") String dbPassword) {
        this.props = props;
        this.environment = environment;
        this.dbPassword = dbPassword;
    }

    @PostConstruct
    void check() {
        List<String> problems = problems();
        if (problems.isEmpty()) return;
        if ("production".equalsIgnoreCase(environment)) {
            throw new IllegalStateException("Refusing to start with KOSH_ENV=production: " + String.join("; ", problems));
        }
        problems.forEach(p -> log.warn("Not safe for production: {}", p));
    }

    List<String> problems() {
        List<String> out = new ArrayList<>();
        String secret = props.jwt().secret();
        if (secret == null || secret.startsWith("dev-only") || secret.getBytes(StandardCharsets.UTF_8).length < 32) {
            out.add("KOSH_JWT_SECRET is the development default or shorter than 32 bytes");
        }
        if (props.passwordReset().logToken()) out.add("KOSH_LOG_RESET_TOKEN=true writes password-reset tokens to the log");
        if ("kosh".equals(dbPassword)) out.add("KOSH_DB_PASSWORD is the development default");
        if (props.metrics().publicEndpoint()) out.add("KOSH_METRICS_PUBLIC=true exposes /actuator/prometheus without sign-in");
        return out;
    }
}
