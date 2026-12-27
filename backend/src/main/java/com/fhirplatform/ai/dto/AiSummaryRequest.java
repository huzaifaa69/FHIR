package com.fhirplatform.ai.dto;

public class AiSummaryRequest {
    private String question;
    private boolean regenerate;

    public AiSummaryRequest() {}

    public AiSummaryRequest(String question) {
        this.question = question;
    }

    public String getQuestion() {
        return question;
    }

    public void setQuestion(String question) {
        this.question = question;
    }

    public boolean isRegenerate() {
        return regenerate;
    }

    public void setRegenerate(boolean regenerate) {
        this.regenerate = regenerate;
    }
}
