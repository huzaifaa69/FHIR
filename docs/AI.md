# AI Architecture & Capabilities

The AI module inside the FHIR Patient Insights Platform provides automated, natural-language summarization of authorized clinical records.

> **CRITICAL DISCLAIMER**: The AI is a grounded summarization feature and **NOT** a diagnostic or treatment recommendation system. It strictly processes existing records and is explicitly instructed not to act as a medical professional.

## Why Ollama & Llama 3.1 8B?
- **Ollama**: Allows us to host open-weights models locally (or inside an isolated VPC) ensuring that no Protected Health Information (PHI) is ever transmitted to a third-party commercial API like OpenAI or Anthropic.
- **Llama 3.1 8B**: Offers a highly efficient, capable instruct model that runs efficiently on consumer hardware or low-cost cloud instances, perfect for grounded text summarization without the overhead of massive 70B+ parameters.

## The PatientContextBuilder Pipeline

The AI is completely isolated from the database and the FHIR layer.

1. **Authorization First**: The `PatientAiController` intercepts the request and verifies the provider has authorized access to the requested `patientId`.
2. **Context Assembly**: The `PatientContextBuilder` fetches Encounters, Observations, and Medications from the local cache. It constructs a dense Markdown string encompassing these details.
3. **Prompt Fencing**: The context is enclosed in explicit delimiters (`<clinical_context> ... </clinical_context>`).
4. **LLM Generation**: The system prompt forces the LLM to only use the provided context and forbids external knowledge generation.
5. **Deterministic Source Tracking**: The LLM output is appended with the absolute resource IDs extracted natively by the backend during the context build. The LLM does not hallucinate these IDs.

## Graceful 503 Behavior
If the Ollama engine goes offline, crashes, or is misconfigured, the `PatientAiController` catches the network timeout and yields a graceful `503 Service Unavailable`. This ensures that the core application (patient search, viewing encounters) remains 100% operational even if the AI subsystem degrades.

## AI Audit Logs
Every AI generation request is audited.
- Logged: Timestamp, User Email, Target Patient ID, Success/Failure, Error messages, Model name.
- Explicitly Excluded: Raw prompts, full clinical contexts, and the actual generated summary text. This prevents the `ai_audit_logs` table from becoming a backdoor vault of highly sensitive aggregated PHI.
