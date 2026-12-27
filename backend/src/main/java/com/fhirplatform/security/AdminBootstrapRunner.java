package com.fhirplatform.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * CLI runner invoked only when {@code --app.bootstrap-admin=true} is passed explicitly.
 * Creates the initial production {@code ADMIN} user from environment variables and refuses
 * to run if any {@code ADMIN} account already exists.
 */
@Component
@ConditionalOnProperty(name = "app.bootstrap-admin", havingValue = "true")
public class AdminBootstrapRunner implements ApplicationRunner {

    private final AdminBootstrapService bootstrapService;
    private final String email;
    private final String password;
    private final String firstName;
    private final String lastName;

    public AdminBootstrapRunner(
            AdminBootstrapService bootstrapService,
            @Value("${BOOTSTRAP_ADMIN_EMAIL:}") String email,
            @Value("${BOOTSTRAP_ADMIN_PASSWORD:}") String password,
            @Value("${BOOTSTRAP_ADMIN_FIRST_NAME:Clinic}") String firstName,
            @Value("${BOOTSTRAP_ADMIN_LAST_NAME:Admin}") String lastName) {
        this.bootstrapService = bootstrapService;
        this.email = email;
        this.password = password;
        this.firstName = firstName;
        this.lastName = lastName;
    }

    @Override
    public void run(ApplicationArguments args) {
        bootstrapService.bootstrapFirstAdmin(email, password, firstName, lastName);
    }
}
