package io.kosh.flags;

import io.kosh.auth.CurrentUser;
import io.kosh.auth.UserRepository;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@RestController
public class FlagController {

    private final FeatureFlags flags;
    private final Deployments deployments;
    private final CurrentUser currentUser;
    private final UserRepository users;

    public FlagController(FeatureFlags flags, Deployments deployments, CurrentUser currentUser, UserRepository users) {
        this.flags = flags;
        this.deployments = deployments;
        this.currentUser = currentUser;
        this.users = users;
    }

    /** Which features are on for the calling merchant. */
    @GetMapping("/v1/features")
    public Map<String, Boolean> features() {
        return flags.forMerchant(currentUser.merchantId());
    }

    @GetMapping("/v1/ops/flags")
    public List<FeatureFlags.Flag> all() {
        return flags.all();
    }

    public record FlagUpdate(Boolean enabled, @Min(0) @Max(100) Integer rolloutPercent, Set<UUID> allowMerchants) {}

    @PutMapping("/v1/ops/flags/{key}")
    public FeatureFlags.Flag update(@PathVariable String key, @Valid @RequestBody FlagUpdate u) {
        String by = users.findById(currentUser.userId()).map(io.kosh.auth.User::getEmail).orElse("unknown");
        return flags.update(key, u.enabled(), u.rolloutPercent(), u.allowMerchants(), by);
    }

    public record ChangeView(Instant at, String kind, String summary) {}

    /** Deploys and flag changes, newest first: "what changed right before this broke?" */
    @GetMapping("/v1/ops/changes")
    public List<ChangeView> changes(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant since) {
        Instant from = since == null ? Instant.now().minus(Duration.ofDays(7)) : since;
        List<ChangeView> out = new ArrayList<>();
        for (Deployments.Deployment d : deployments.since(from)) {
            out.add(new ChangeView(d.startedAt(), "DEPLOY", "Kosh " + d.version()
                    + (d.commitSha() == null ? "" : " (" + d.commitSha().substring(0, Math.min(8, d.commitSha().length())) + ")")
                    + " started on " + d.host()));
        }
        for (FeatureFlags.Change c : flags.changesSince(from)) {
            out.add(new ChangeView(c.changedAt(), "FLAG", c.flagKey() + ": " + c.before() + " -> " + c.after() + " by " + c.changedBy()));
        }
        out.sort(Comparator.comparing(ChangeView::at).reversed());
        return out;
    }
}
