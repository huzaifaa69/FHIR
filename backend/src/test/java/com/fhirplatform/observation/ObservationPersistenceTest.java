package com.fhirplatform.observation;

import com.fhirplatform.fhir.mapper.ObservationMapper;
import com.fhirplatform.patient.Patient;
import com.fhirplatform.patient.PatientRepository;
import jakarta.persistence.EntityManager;
import org.hl7.fhir.r4.model.CodeableConcept;
import org.hl7.fhir.r4.model.Coding;
import org.hl7.fhir.r4.model.DateTimeType;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.Date;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class ObservationPersistenceTest {

    @Autowired
    private PatientRepository patientRepository;

    @Autowired
    private ObservationRepository observationRepository;

    @Autowired
    private ObservationMapper observationMapper;

    @Autowired
    private EntityManager entityManager;

    @Test
    void storesAndReadsBackObservationValueOver255CharactersInFull() {
        Patient patient = patientRepository.save(
                new Patient("prapare-test-patient", "Jane", "Doe", LocalDate.of(1975, 4, 12), "female")
        );

        org.hl7.fhir.r4.model.Observation fhirObs = new org.hl7.fhir.r4.model.Observation();
        fhirObs.setId("Observation/prapare-long-1");
        fhirObs.setStatus(org.hl7.fhir.r4.model.Observation.ObservationStatus.FINAL);
        fhirObs.addCategory(new CodeableConcept().addCoding(new Coding().setCode("survey")));
        fhirObs.setCode(new CodeableConcept().addCoding(
                new Coding().setCode("93025-5").setDisplay("Protocol for Responding to and Assessing Patients' Assets, Risks, and Experiences [PRAPARE]")));
        fhirObs.setEffective(new DateTimeType(new Date()));

        String[][] qaPairs = {
                {"Within the last year, have you been afraid of your partner or ex-partner", "No"},
                {"Do you feel physically and emotionally safe where you currently live [PRAPARE]", "Yes"},
                {"Are you a refugee", "No"},
                {"Have you spent more than 2 nights in a row in a jail, prison, detention center, or juvenile correctional facility in past 1 year [PRAPARE]", "No"},
                {"In the past year, have you or any family members you live with been unable to get utilities when it was really needed", "No"}
        };
        for (String[] pair : qaPairs) {
            org.hl7.fhir.r4.model.Observation.ObservationComponentComponent comp = fhirObs.addComponent();
            comp.setCode(new CodeableConcept().setText(pair[0]));
            comp.setValue(new CodeableConcept().setText(pair[1]));
        }

        Observation mapped = observationMapper.mapToInternal(fhirObs, patient, null);
        assertThat(mapped.getValue()).isNotNull();
        assertThat(mapped.getValue().length()).isGreaterThan(255);
        assertThat(mapped.getValue()).endsWith("unable to get utilities when it was really needed: No");

        observationRepository.save(mapped);
        entityManager.flush();
        entityManager.clear();

        Observation reloaded = observationRepository.findByFhirId("prapare-long-1").orElseThrow();
        assertThat(reloaded.getValue()).isEqualTo(mapped.getValue());
        assertThat(reloaded.getValue().length()).isGreaterThan(255);
        assertThat(reloaded.getValue()).contains("juvenile correctional facility in past 1 year [PRAPARE]: No");
    }
}
