package com.fhirplatform.config;

import org.junit.jupiter.api.Test;
import org.springframework.boot.actuate.info.Info;
import org.springframework.mock.env.MockEnvironment;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class AppProfileInfoContributorTest {

    @Test
    @SuppressWarnings("unchecked")
    void devProfileEnablesDemoMode() {
        MockEnvironment env = new MockEnvironment().withProperty("spring.profiles.active", "dev");
        env.setActiveProfiles("dev");

        Info.Builder builder = new Info.Builder();
        new AppProfileInfoContributor(env).contribute(builder);

        Map<String, Object> envInfo = (Map<String, Object>) builder.build().getDetails().get("environment");
        assertThat(envInfo.get("demoMode")).isEqualTo(true);
        assertThat((List<String>) envInfo.get("profiles")).containsExactly("dev");
    }

    @Test
    @SuppressWarnings("unchecked")
    void demoProfileEnablesDemoMode() {
        MockEnvironment env = new MockEnvironment();
        env.setActiveProfiles("demo");

        Info.Builder builder = new Info.Builder();
        new AppProfileInfoContributor(env).contribute(builder);

        Map<String, Object> envInfo = (Map<String, Object>) builder.build().getDetails().get("environment");
        assertThat(envInfo.get("demoMode")).isEqualTo(true);
        assertThat((List<String>) envInfo.get("profiles")).containsExactly("demo");
    }

    @Test
    @SuppressWarnings("unchecked")
    void prodProfileAlwaysDisablesDemoMode() {
        MockEnvironment prodOnly = new MockEnvironment();
        prodOnly.setActiveProfiles("prod");

        Info.Builder prodBuilder = new Info.Builder();
        new AppProfileInfoContributor(prodOnly).contribute(prodBuilder);
        Map<String, Object> prodInfo = (Map<String, Object>) prodBuilder.build().getDetails().get("environment");
        assertThat(prodInfo.get("demoMode")).isEqualTo(false);
        assertThat((List<String>) prodInfo.get("profiles")).containsExactly("prod");

        // Even if dev and prod are simultaneously active, prod takes precedence and hides demoMode
        MockEnvironment mixed = new MockEnvironment();
        mixed.setActiveProfiles("dev", "prod");

        Info.Builder mixedBuilder = new Info.Builder();
        new AppProfileInfoContributor(mixed).contribute(mixedBuilder);
        Map<String, Object> mixedInfo = (Map<String, Object>) mixedBuilder.build().getDetails().get("environment");
        assertThat(mixedInfo.get("demoMode")).isEqualTo(false);
    }
}
