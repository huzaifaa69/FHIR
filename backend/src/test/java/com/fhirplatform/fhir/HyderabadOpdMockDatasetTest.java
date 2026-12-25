package com.fhirplatform.fhir;

import com.fhirplatform.fhir.client.adapter.MockFhirProviderAdapter;
import com.fhirplatform.fhir.mapper.MedicationMapper;
import com.fhirplatform.fhir.model.FhirSearchCriteria;
import com.fhirplatform.medication.Medication;
import org.hl7.fhir.r4.model.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
class HyderabadOpdMockDatasetTest {

    @Autowired
    private MockFhirProviderAdapter mockAdapter;

    @Autowired
    private MedicationMapper medicationMapper;

    private record ExpectedCounts(int conditions, int allergies, int encounters, int observations, int medications, int appointments) {}

    private static final Map<String, ExpectedCounts> EXPECTED = Map.of(
            "opd-patient-1", new ExpectedCounts(2, 1, 5, 19, 3, 2),
            "opd-patient-2", new ExpectedCounts(1, 0, 3, 8, 1, 2),
            "opd-patient-3", new ExpectedCounts(2, 1, 3, 10, 2, 2),
            "opd-patient-4", new ExpectedCounts(1, 1, 4, 9, 2, 2),
            "opd-patient-5", new ExpectedCounts(3, 1, 4, 14, 6, 2),
            "opd-patient-6", new ExpectedCounts(0, 0, 1, 3, 0, 2),
            "opd-patient-7", new ExpectedCounts(2, 1, 26, 42, 3, 2),
            "opd-patient-8", new ExpectedCounts(3, 3, 4, 10, 7, 2)
    );

    @Test
    void loadsAll8SyntheticOpdPatientsWithExpectedResourceCountsAndSyntheticMarkers() {
        List<Patient> allPatients = mockAdapter.searchPatients(new FhirSearchCriteria()).resources();
        // Existing mock patients preserved first (mock-patient-1 at index 0) + 8 OPD demo patients
        assertThat(allPatients.get(0).getIdElement().getIdPart()).isEqualTo("mock-patient-1");
        assertThat(allPatients).hasSizeGreaterThanOrEqualTo(10);

        Set<String> genders = new HashSet<>();

        for (int i = 1; i <= 8; i++) {
            String pid = "opd-patient-" + i;
            Patient fhirPatient = mockAdapter.getPatient(pid).orElseThrow();

            // Synthetic-demo marker and no real-looking phone/address/govt IDs
            assertThat(fhirPatient.getIdentifier())
                    .anyMatch(id -> "synthetic-demo".equals(id.getSystem()));
            assertThat(fhirPatient.getTelecom()).isEmpty();
            assertThat(fhirPatient.getAddress()).isEmpty();
            genders.add(fhirPatient.getGender().toCode());

            LocalDate dob = fhirPatient.getBirthDate().toInstant().atZone(ZoneId.of("UTC")).toLocalDate();
            int ageIn2026 = LocalDate.of(2026, 12, 25).getYear() - dob.getYear();
            assertThat(ageIn2026).isBetween(35, 72);

            FhirSearchCriteria criteria = new FhirSearchCriteria();
            criteria.setPatientId(pid);

            List<Condition> conditions = mockAdapter.searchConditions(criteria).resources();
            List<AllergyIntolerance> allergies = mockAdapter.searchAllergies(criteria).resources();
            List<Encounter> encounters = mockAdapter.searchEncounters(criteria).resources();
            List<Observation> observations = mockAdapter.searchObservations(criteria).resources();
            List<MedicationRequest> medications = mockAdapter.searchMedications(criteria).resources();
            List<Appointment> appointments = mockAdapter.searchAppointments(criteria).resources();

            ExpectedCounts exp = EXPECTED.get(pid);
            assertThat(conditions).as("%s conditions", pid).hasSize(exp.conditions());
            assertThat(allergies).as("%s allergies", pid).hasSize(exp.allergies());
            assertThat(encounters).as("%s encounters", pid).hasSize(exp.encounters());
            assertThat(observations).as("%s observations", pid).hasSize(exp.observations());
            assertThat(medications).as("%s medications", pid).hasSize(exp.medications());
            assertThat(appointments).as("%s appointments", pid).hasSize(exp.appointments());

            // All encounters are AMB outpatient visits
            assertThat(encounters).allSatisfy(e ->
                    assertThat(e.getClass_().getCode()).isEqualTo("AMB"));
        }

        // Mixed sex across dataset
        assertThat(genders).containsExactlyInAnyOrder("male", "female");

        // Explicit scenario invariants
        FhirSearchCriteria c2 = new FhirSearchCriteria();
        c2.setPatientId("opd-patient-2");
        assertThat(mockAdapter.searchAllergies(c2).resources()).isEmpty();

        FhirSearchCriteria c6 = new FhirSearchCriteria();
        c6.setPatientId("opd-patient-6");
        assertThat(mockAdapter.searchObservations(c6).resources().size()).isLessThan(5);

        FhirSearchCriteria c7 = new FhirSearchCriteria();
        c7.setPatientId("opd-patient-7");
        assertThat(mockAdapter.searchObservations(c7).resources().size()).isGreaterThan(30);
        assertThat(mockAdapter.searchEncounters(c7).resources().size()).isGreaterThan(25);

        FhirSearchCriteria c8 = new FhirSearchCriteria();
        c8.setPatientId("opd-patient-8");
        assertThat(mockAdapter.searchAllergies(c8).resources())
                .anyMatch(a -> a.getCriticality() == AllergyIntolerance.AllergyIntoleranceCriticality.HIGH);
        assertThat(mockAdapter.searchConditions(c8).resources())
                .anyMatch(c -> "resolved".equals(c.getClinicalStatus().getCodingFirstRep().getCode()));
    }

    @Test
    void preservesVerbatimIndianOpdDosageInstructionsThroughMedicationMapper() {
        com.fhirplatform.patient.Patient dummy = new com.fhirplatform.patient.Patient(
                "opd-patient-1", "Rameshwar", "Kulkarni", LocalDate.of(1968, 4, 14), "male");

        FhirSearchCriteria c1 = new FhirSearchCriteria();
        c1.setPatientId("opd-patient-1");
        List<String> opd1Dosages = mockAdapter.searchMedications(c1).resources().stream()
                .map(m -> medicationMapper.mapToInternal(m, dummy))
                .map(Medication::getDosageInstruction)
                .toList();
        assertThat(opd1Dosages).containsExactlyInAnyOrder("1-0-1 after food", "OD", "0-0-1 at night");

        FhirSearchCriteria c2 = new FhirSearchCriteria();
        c2.setPatientId("opd-patient-2");
        List<String> opd2Dosages = mockAdapter.searchMedications(c2).resources().stream()
                .map(m -> medicationMapper.mapToInternal(m, dummy))
                .map(Medication::getDosageInstruction)
                .toList();
        assertThat(opd2Dosages).containsExactly("once daily on empty stomach");

        FhirSearchCriteria c4 = new FhirSearchCriteria();
        c4.setPatientId("opd-patient-4");
        List<String> opd4Dosages = mockAdapter.searchMedications(c4).resources().stream()
                .map(m -> medicationMapper.mapToInternal(m, dummy))
                .map(Medication::getDosageInstruction)
                .toList();
        assertThat(opd4Dosages).containsExactlyInAnyOrder("SOS", "0-0-1");
    }
}
