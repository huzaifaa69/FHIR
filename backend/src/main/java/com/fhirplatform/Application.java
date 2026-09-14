package com.fhirplatform;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * FHIR Patient Insights &amp; Interoperability Platform.
 *
 * <p>A production-oriented healthcare interoperability prototype that connects
 * FHIR-compatible EHR systems to a secure provider-facing application.</p>
 *
 * <p><strong>Disclaimer:</strong> This application uses synthetic data only.
 * It is not certified for HIPAA, ONC, or production clinical use.</p>
 */
@SpringBootApplication
public class Application {

    public static void main(String[] args) {
        SpringApplication.run(Application.class, args);
    }
}
