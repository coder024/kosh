package io.kosh.auth;

import io.kosh.common.KoshProperties;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

@Component
class AdminBootstrap implements ApplicationRunner {

    private final AuthService auth;
    private final KoshProperties props;

    AdminBootstrap(AuthService auth, KoshProperties props) {
        this.auth = auth;
        this.props = props;
    }

    @Override
    public void run(ApplicationArguments args) {
        KoshProperties.Bootstrap b = props.bootstrap();
        if (b != null && StringUtils.hasText(b.adminEmail()) && StringUtils.hasText(b.adminPassword())) {
            auth.ensureAdmin(b.adminEmail(), b.adminPassword());
        }
    }
}
