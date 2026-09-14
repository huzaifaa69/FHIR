package com.fhirplatform.fhir.model;

import java.util.HashMap;
import java.util.Map;

/**
 * Defines search parameters for querying FHIR resources.
 */
public class FhirSearchCriteria {
    private String patientId;
    private Integer count;
    private final Map<String, String> additionalParams = new HashMap<>();

    public String getPatientId() { return patientId; }
    public void setPatientId(String patientId) { this.patientId = patientId; }

    public Integer getCount() { return count; }
    public void setCount(Integer count) { this.count = count; }

    public Map<String, String> getAdditionalParams() { return additionalParams; }
    public void addParam(String key, String value) { this.additionalParams.put(key, value); }
}
