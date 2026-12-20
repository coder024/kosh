package io.kosh.flags;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.boot.info.BuildProperties;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.net.InetAddress;
import java.time.Instant;
import java.util.List;

/** Records each start of the app, so incidents can be lined up against deploys. */
@Component
public class Deployments {

    private static final Logger log = LoggerFactory.getLogger(Deployments.class);

    private final JdbcTemplate jdbc;
    private final ObjectProvider<BuildProperties> build;

    public Deployments(JdbcTemplate jdbc, ObjectProvider<BuildProperties> build) {
        this.jdbc = jdbc;
        this.build = build;
    }

    public record Deployment(String version, String commitSha, String host, Instant startedAt) {}

    @EventListener(ApplicationReadyEvent.class)
    void recordStart() {
        try {
            BuildProperties b = build.getIfAvailable();
            String commit = firstNonBlank(System.getenv("RENDER_GIT_COMMIT"), System.getenv("KOSH_COMMIT"));
            String host = InetAddress.getLocalHost().getHostName();
            jdbc.update("INSERT INTO deployments (version, commit_sha, host) VALUES (?, ?, ?)",
                    b == null ? "dev" : b.getVersion(), commit, host.length() > 100 ? host.substring(0, 100) : host);
            log.info("Kosh {} started (commit {})", b == null ? "dev" : b.getVersion(), commit == null ? "unknown" : commit);
        } catch (Exception e) {
            log.warn("Could not record deployment: {}", e.getMessage());
        }
    }

    public List<Deployment> since(Instant since) {
        return jdbc.query("SELECT version, commit_sha, host, started_at FROM deployments WHERE started_at >= ? ORDER BY started_at DESC LIMIT 100",
                (rs, i) -> new Deployment(rs.getString(1), rs.getString(2), rs.getString(3), rs.getTimestamp(4).toInstant()),
                java.sql.Timestamp.from(since));
    }

    private static String firstNonBlank(String... values) {
        for (String v : values) if (v != null && !v.isBlank()) return v;
        return null;
    }
}
