package com.fhirplatform.security;

import com.fhirplatform.patient.Patient;
import jakarta.persistence.*;

import java.time.Instant;
import java.util.UUID;

/**
 * Links an application user (STAFF or PROVIDER) to a patient they are authorized to access.
 */
@Entity
@Table(
        name = "user_patient_assignments",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_user_patient_assignment",
                columnNames = {"user_id", "patient_id"}
        )
)
public class UserPatientAssignment {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "patient_id", nullable = false)
    private Patient patient;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    protected UserPatientAssignment() {}

    public UserPatientAssignment(User user, Patient patient) {
        this.user = user;
        this.patient = patient;
    }

    public UUID getId() { return id; }
    public User getUser() { return user; }
    public Patient getPatient() { return patient; }
    public Instant getCreatedAt() { return createdAt; }
}
