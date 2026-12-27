package com.fhirplatform.security;

import com.fhirplatform.clinical.ClinicalService;
import com.fhirplatform.patient.Patient;
import com.fhirplatform.patient.PatientRepository;
import com.fhirplatform.security.dto.LoginRequest;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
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

    @Autowired
    private UserPatientAssignmentRepository assignmentRepository;

    @Autowired
    private ClinicalService clinicalService;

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

        User provider = userRepository.findByEmail("provider@demo.com").orElseThrow();
        User staff = userRepository.findByEmail("staff@demo.com").orElseThrow();

        // All 8 synthetic Hyderabad OPD patients are synced with clinical data and assigned per policy
        for (int i = 1; i <= 8; i++) {
            String fhirId = "opd-patient-" + i;
            Patient p = patientRepository.findByFhirId(fhirId).orElseThrow();
            assertThat(assignmentRepository.existsByUserIdAndPatientId(provider.getId(), p.getId())).isTrue();
            boolean shouldBeAssignedToStaff = i <= 4;
            assertThat(assignmentRepository.existsByUserIdAndPatientId(staff.getId(), p.getId()))
                    .isEqualTo(shouldBeAssignedToStaff);
        }

        Patient opd1 = patientRepository.findByFhirId("opd-patient-1").orElseThrow();
        assertThat(clinicalService.getMedications(opd1.getId()))
                .extracting("dosageInstruction")
                .containsExactlyInAnyOrder("1-0-1 after food", "OD", "0-0-1 at night");
        assertThat(clinicalService.getAllergies(opd1.getId())).hasSize(1);

        Patient opd2 = patientRepository.findByFhirId("opd-patient-2").orElseThrow();
        assertThat(clinicalService.getAllergies(opd2.getId())).isEmpty();

        Patient opd7 = patientRepository.findByFhirId("opd-patient-7").orElseThrow();
        assertThat(clinicalService.getObservations(opd7.getId()).size()).isGreaterThan(30);
        assertThat(clinicalService.getEncounters(opd7.getId()).size()).isGreaterThan(25);

        for (String email : new String[]{"admin@demo.com", "provider@demo.com", "staff@demo.com"}) {
            MvcResult loginRes = mockMvc.perform(post("/api/auth/login")
                            .with(csrf())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new LoginRequest(email, "Demo123!"))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.accessToken").doesNotExist())
                    .andExpect(jsonPath("$.user.email").value(email))
                    .andReturn();
            List<String> setCookies = loginRes.getResponse().getHeaders(HttpHeaders.SET_COOKIE);
            assertThat(setCookies).anyMatch(c -> c.startsWith("access_token=") && c.contains("HttpOnly"));
            assertThat(setCookies).anyMatch(c -> c.startsWith("refresh_token=") && c.contains("HttpOnly"));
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
    void actuatorInfoExposesDevProfileAndDemoModeTrue() throws Exception {
        mockMvc.perform(get("/actuator/info"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.environment.demoMode").value(true))
                .andExpect(jsonPath("$.environment.profiles[0]").value("dev"))
                .andExpect(jsonPath("$.app.name").value("FHIR Patient Insights Platform"));
    }

    @Test
    void flywayV3MigrationDoesNotSeedUsersInProduction() throws Exception {
        String v3Sql = new ClassPathResource("db/migration/V3__seed_demo_users.sql")
                .getContentAsString(StandardCharsets.UTF_8);
        assertThat(v3Sql).doesNotContainIgnoringCase("INSERT INTO users");
    }
}
