package com.fhirplatform.config;

import org.springframework.boot.actuate.info.Info;
import org.springframework.boot.actuate.info.InfoContributor;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * Exposes active Spring profile metadata on the existing {@code /actuator/info} endpoint
 * so the frontend can display a synthetic-data demo banner in {@code dev}/{@code demo}
 * profiles while always hiding it in {@code prod}.
 */
@Component
public class AppProfileInfoContributor implements InfoContributor {

    private final Environment environment;

    public AppProfileInfoContributor(Environment environment) {
        this.environment = environment;
    }

    @Override
    public void contribute(Info.Builder builder) {
        String[] activeProfiles = environment.getActiveProfiles();
        List<String> profiles = List.of(activeProfiles);

        boolean isProd = Arrays.stream(activeProfiles)
                .anyMatch(p -> "prod".equalsIgnoreCase(p));
        boolean demoMode = !isProd && Arrays.stream(activeProfiles)
                .anyMatch(p -> "dev".equalsIgnoreCase(p) || "demo".equalsIgnoreCase(p));

        int idleTimeoutMinutes = environment.getProperty("app.auth.idle-timeout-minutes", Integer.class, 15);
        boolean requireConsent = environment.getProperty("pilot.require-consent", Boolean.class, false);

        builder.withDetail("environment", Map.of(
                "profiles", profiles,
                "demoMode", demoMode,
                "idleTimeoutMinutes", idleTimeoutMinutes,
                "requireConsent", requireConsent
        ));
    }
}
