package com.fhirplatform.security;

import com.fhirplatform.fhir.config.FhirConfig;
import com.fhirplatform.fhir.config.RemoteFhirConfig;
import com.fhirplatform.security.jwt.JwtTokenProvider;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.context.PropertyPlaceholderAutoConfiguration;
import org.springframework.boot.context.config.ConfigDataEnvironmentPostProcessor;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

class ProdSecretValidationTest {

    private ApplicationContextRunner prodRunner() {
        return new ApplicationContextRunner()
                .withInitializer(ctx -> ConfigDataEnvironmentPostProcessor.applyTo(ctx.getEnvironment()))
                .withConfiguration(AutoConfigurations.of(PropertyPlaceholderAutoConfiguration.class))
                .withPropertyValues("spring.profiles.active=prod")
                .withUserConfiguration(JwtTokenProvider.class);
    }

    @Test
    void prodFailsToStartWhenJwtSecretIsMissing() {
        prodRunner().run(context -> assertThat(context).hasFailed());
    }

    @Test
    void prodFailsToStartWhenJwtSecretIsShorterThan32Characters() {
        prodRunner()
                .withPropertyValues("JWT_SECRET=too-short-secret-12345")
                .run(context -> assertThat(context)
                        .hasFailed()
                        .getFailure()
                        .hasStackTraceContaining("at least 32 characters"));
    }

    @Test
    void prodStartsWhenJwtSecretIsAtLeast32Characters() {
        prodRunner()
                .withPropertyValues("JWT_SECRET=a-valid-production-secret-key-that-is-over-32-chars")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).hasSingleBean(JwtTokenProvider.class);
                });
    }

    @Test
    void remoteFhirConfigFailsWithoutExplicitTokenInProd() {
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(PropertyPlaceholderAutoConfiguration.class))
                .withPropertyValues("spring.profiles.active=prod", "fhir.provider=remote")
                .withUserConfiguration(FhirConfig.class, RemoteFhirConfig.class)
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    void remoteFhirConfigAllowsOptionalTokenInNonProdProfile() {
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(PropertyPlaceholderAutoConfiguration.class))
                .withPropertyValues(
                        "spring.profiles.active=dev",
                        "fhir.provider=remote",
                        "fhir.remote.base-url=http://localhost:8090/fhir")
                .withUserConfiguration(FhirConfig.class, RemoteFhirConfig.class)
                .run(context -> assertThat(context).hasNotFailed());
    }

    @Test
    void prodDisablesSwaggerAndApiDocsWhileDevKeepsThemEnabled() {
        prodRunner()
                .withPropertyValues("JWT_SECRET=a-valid-production-secret-key-that-is-over-32-chars")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context.getEnvironment().getProperty("springdoc.api-docs.enabled")).isEqualTo("false");
                    assertThat(context.getEnvironment().getProperty("springdoc.swagger-ui.enabled")).isEqualTo("false");
                });

        new ApplicationContextRunner()
                .withInitializer(ctx -> ConfigDataEnvironmentPostProcessor.applyTo(ctx.getEnvironment()))
                .withConfiguration(AutoConfigurations.of(PropertyPlaceholderAutoConfiguration.class))
                .withPropertyValues("spring.profiles.active=dev")
                .withUserConfiguration(JwtTokenProvider.class)
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context.getEnvironment().getProperty("springdoc.api-docs.enabled")).isNotEqualTo("false");
                    assertThat(context.getEnvironment().getProperty("springdoc.swagger-ui.enabled")).isNotEqualTo("false");
                });
    }
}
