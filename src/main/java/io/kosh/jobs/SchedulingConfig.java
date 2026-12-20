package io.kosh.jobs;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Turns on @Scheduled jobs. Each job also checks kosh.jobs.enabled, so tests can switch
 * them off and call them directly for deterministic results. Jobs claim work with
 * SELECT ... FOR UPDATE SKIP LOCKED, so running several Kosh instances is safe.
 */
@Configuration
@EnableScheduling
public class SchedulingConfig {}
