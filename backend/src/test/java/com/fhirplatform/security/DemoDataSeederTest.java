package com.fhirplatform.security;

import com.fhirplatform.patient.PatientRepository;
import com.fhirplatform.security.dto.LoginRequest;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("dev")
class DemoDataSeederTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private PatientRepository patientRepository;

    @Autowired
    private UserRepository userRepository;

    @Test
    void demoPasswordHashMatchesDemo123AndNotPassword() {
        BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(10);
        assertThat(encoder.matches("Demo123!", DemoDataSeeder.DEMO_PASSWORD_HASH)).isTrue();
        assertThat(encoder.matches("password", DemoDataSeeder.DEMO_PASSWORD_HASH)).isFalse();
    }

    @Test
    void devProfileSeedsDemoUsersAndPatientsAndAllowsLoginWithDemo123() throws Exception {
        assertThat(userRepository.findByEmail("admin@demo.com")).isPresent();
        assertThat(userRepository.findByEmail("provider@demo.com")).isPresent();
        assertThat(userRepository.findByEmail("staff@demo.com")).isPresent();
        assertThat(patientRepository.findByFhirId("mock-patient-1")).isPresent();
        assertThat(patientRepository.findByFhirId("mock-patient-2")).isPresent();

        for (String email : new String[]{"admin@demo.com", "provider@demo.com", "staff@demo.com"}) {
            mockMvc.perform(post("/api/auth/login")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new LoginRequest(email, "Demo123!"))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.accessToken").isNotEmpty())
                    .andExpect(jsonPath("$.user.email").value(email));
        }
    }

    @Test
    void demoSeederIsNeverRegisteredInProdProfile() {
        new ApplicationContextRunner()
                .withPropertyValues("spring.profiles.active=prod")
                .withUserConfiguration(DemoDataSeeder.class)
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).doesNotHaveBean(DemoDataSeeder.class);
                });
    }

    @Test
    void flywayV3MigrationDoesNotSeedUsersInProduction() throws Exception {
        String v3Sql = new ClassPathResource("db/migration/V3__seed_demo_users.sql")
                .getContentAsString(StandardCharsets.UTF_8);
        assertThat(v3Sql).doesNotContainIgnoringCase("INSERT INTO users");
    }
}
