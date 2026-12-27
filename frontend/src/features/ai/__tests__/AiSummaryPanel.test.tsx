import { render, screen, fireEvent, waitFor, act, within } from '@testing-library/react';
import AiSummaryPanel from '../AiSummaryPanel';
import api from '../../../api/axios';
import { vi } from 'vitest';

vi.mock('../../../api/axios');

describe('AiSummaryPanel', () => {
  const mockPatientId = 'test-patient-id';

  beforeEach(() => {
    vi.resetAllMocks();
    vi.useRealTimers();
    // Default initial status check returns idle
    (api.get as any).mockResolvedValue({ data: { status: 'idle', cached: false } });
  });

  afterEach(() => {
    vi.useRealTimers();
  });

  it('renders initial state with mandatory clinical disclaimer', async () => {
    render(<AiSummaryPanel patientId={mockPatientId} />);
    expect(screen.getByText('AI Patient Summary')).toBeInTheDocument();
    expect(screen.getByText(/AI-generated summary\. Verify against the source records\./i)).toBeInTheDocument();
    await waitFor(() => {
      expect(api.get).toHaveBeenCalledWith(`/api/patients/${mockPatientId}/ai/summary/status`);
    });
  });

  it('immediately displays cached summary on mount with From cache badge and Regenerate button', async () => {
    (api.get as any).mockResolvedValueOnce({
      data: {
        status: 'ready',
        cached: true,
        generatedAt: '2026-05-02T10:00:00Z',
        summary: {
          auditLogId: 'audit-cached',
          patientId: mockPatientId,
          summary: '- Allergic to Penicillin [AllergyIntolerance/mock-allergy-1 | 2020-05-12].',
          statements: [
            {
              text: 'Allergic to Penicillin.',
              sources: [{ resourceType: 'AllergyIntolerance', resourceId: 'mock-allergy-1', date: '2020-05-12' }],
              verified: true,
            },
          ],
          sources: [{ resourceType: 'AllergyIntolerance', resourceId: 'mock-allergy-1', date: '2020-05-12' }],
          generatedBy: 'Ollama (llama3.1:8b)',
          grounded: true,
          disclaimer: 'AI-generated summary. Verify against the source records.',
          generatedAt: '2026-05-02T10:00:00Z',
          cached: true,
        },
      },
    });
    (api.post as any).mockResolvedValueOnce({
      data: { status: 'pending', cached: false, startedAt: new Date().toISOString() },
    });

    render(<AiSummaryPanel patientId={mockPatientId} />);

    await waitFor(() => {
      expect(screen.getByText('Allergic to Penicillin.')).toBeInTheDocument();
      expect(screen.getByText('From cache')).toBeInTheDocument();
      expect(screen.getByText(/Generated at /i)).toBeInTheDocument();
      expect(screen.getByRole('button', { name: /Regenerate/i })).toBeInTheDocument();
    });

    // Clicking Regenerate clears cache via /start with regenerate=true
    fireEvent.click(screen.getByRole('button', { name: /Regenerate/i }));
    await waitFor(() => {
      expect(api.post).toHaveBeenCalledWith(
        `/api/patients/${mockPatientId}/ai/summary/start`,
        { question: undefined, regenerate: true }
      );
      expect(screen.getByText(/Generating summary \(can take a few minutes on this computer\)\.\.\./i)).toBeInTheDocument();
    });
  });

  it('starts async generation, shows elapsed timer while polling every 3s, and renders ready summary with feedback', async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true });
    const nowIso = new Date().toISOString();

    (api.get as any)
      .mockResolvedValueOnce({ data: { status: 'idle', cached: false } }) // mount
      .mockResolvedValueOnce({
        data: {
          status: 'ready',
          cached: false,
          generatedAt: '2026-05-02T10:05:00Z',
          summary: {
            auditLogId: 'audit-123',
            patientId: mockPatientId,
            summary: '- Blood pressure was 120 mmHg [Observation/mock-obs-1].',
            statements: [
              {
                text: 'Blood pressure was 120 mmHg.',
                sources: [{ resourceType: 'Observation', resourceId: 'mock-obs-1', date: '2024-05-01' }],
                verified: true,
              },
              {
                text: 'Patient appears generally stable.',
                sources: [],
                verified: false,
              },
              {
                text: 'Not in the record',
                sources: [],
                verified: true,
              },
            ],
            sources: [{ resourceType: 'Observation', resourceId: 'mock-obs-1', date: '2024-05-01' }],
            generatedBy: 'Ollama (llama3.1:8b)',
            grounded: true,
            disclaimer: 'AI-generated summary. Verify against the source records.',
            generatedAt: '2026-05-02T10:05:00Z',
            cached: false,
          },
        },
      });

    (api.post as any)
      .mockResolvedValueOnce({ data: { status: 'pending', cached: false, startedAt: nowIso } }) // /start
      .mockResolvedValueOnce({ data: { id: 'fb-1', accurate: true } }); // /feedback

    render(<AiSummaryPanel patientId={mockPatientId} />);
    await waitFor(() => expect(api.get).toHaveBeenCalledTimes(1));

    const generateBtn = screen.getByRole('button', { name: /Generate Summary/i });
    fireEvent.click(generateBtn);

    await waitFor(() => {
      expect(screen.getByText(/Generating summary \(can take a few minutes on this computer\)\.\.\./i)).toBeInTheDocument();
      expect(screen.getByText(/Elapsed:/i)).toBeInTheDocument();
    });
    expect(generateBtn).toBeDisabled();

    // Advance 3 seconds to trigger poll and flush async status response
    await act(async () => {
      await vi.advanceTimersByTimeAsync(3100);
    });

    await waitFor(() => {
      expect(screen.getByText('Blood pressure was 120 mmHg.')).toBeInTheDocument();
      expect(screen.getByText('Patient appears generally stable.')).toBeInTheDocument();
      expect(screen.getByText('Not in the record')).toBeInTheDocument();
      expect(screen.getAllByText('Observation/mock-obs-1 (2024-05-01)').length).toBeGreaterThanOrEqual(1);
    });

    // Exactly one Unverified badge (for the uncited statement)
    const unverifiedBadges = screen.getAllByText('Unverified');
    expect(unverifiedBadges).toHaveLength(1);
    expect(screen.getByLabelText('Unverified: No matching source record. Check manually.')).toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: /Mark Accurate/i }));

    await waitFor(() => {
      expect(api.post).toHaveBeenCalledWith(
        `/api/patients/${mockPatientId}/ai/summary/feedback`,
        { auditLogId: 'audit-123', accurate: true }
      );
      expect(screen.getByText(/Feedback saved: marked as accurate/i)).toBeInTheDocument();
    });
  });

  it('renders System count, Condition, and AllergyIntolerance chips on cache-hit start', async () => {
    (api.post as any).mockResolvedValueOnce({
      data: {
        status: 'ready',
        cached: true,
        summary: {
          auditLogId: 'audit-456',
          patientId: mockPatientId,
          summary: '- Encounters shown: 20 of 35 total [RECORD COUNTS].',
          statements: [
            {
              text: 'Encounters shown: 20 of 35 total.',
              sources: [{ resourceType: 'System', resourceId: 'RECORD COUNTS' }],
              verified: true,
            },
            {
              text: 'Allergic to Penicillin.',
              sources: [{ resourceType: 'AllergyIntolerance', resourceId: 'mock-allergy-1', date: '2020-05-12' }],
              verified: true,
            },
            {
              text: 'Active condition: Essential hypertension.',
              sources: [{ resourceType: 'Condition', resourceId: 'mock-condition-1', date: '2021-03-10' }],
              verified: true,
            },
          ],
          sources: [
            { resourceType: 'AllergyIntolerance', resourceId: 'mock-allergy-1', date: '2020-05-12' },
            { resourceType: 'Condition', resourceId: 'mock-condition-1', date: '2021-03-10' },
          ],
          generatedBy: 'Ollama (llama3.1:8b)',
          grounded: true,
          disclaimer: 'AI-generated summary. Verify against the source records.',
          generatedAt: '2026-05-02T10:00:00Z',
          cached: true,
        },
      },
    });

    render(<AiSummaryPanel patientId={mockPatientId} />);
    await waitFor(() => expect(api.get).toHaveBeenCalledTimes(1));

    fireEvent.click(screen.getByRole('button', { name: /Generate Summary/i }));

    await waitFor(() => {
      expect(screen.getByText('System count')).toBeInTheDocument();
      expect(screen.getAllByText('AllergyIntolerance/mock-allergy-1 (2020-05-12)').length).toBeGreaterThanOrEqual(1);
      expect(screen.getAllByText('Condition/mock-condition-1 (2021-03-10)').length).toBeGreaterThanOrEqual(1);
      expect(screen.getByText('From cache')).toBeInTheDocument();
    });

    expect(screen.queryByText(/System\/RECORD COUNTS/i)).not.toBeInTheDocument();
    expect(screen.queryByText('Unverified')).not.toBeInTheDocument();
  });

  it('renders separate From the records and AI overview blocks in order with scoped disclaimer and feedback', async () => {
    (api.get as any).mockResolvedValueOnce({
      data: {
        status: 'ready',
        cached: false,
        generatedAt: '2026-11-12T10:00:00Z',
        summary: {
          auditLogId: 'audit-split',
          patientId: mockPatientId,
          summary: '- Four outpatient visits recorded [RECORD COUNTS].',
          statements: [
            {
              text: 'Allergy to Penicillin (high criticality) — Generalized skin rash and hives.',
              sources: [{ resourceType: 'AllergyIntolerance', resourceId: 'opd1-alg-1', date: '2025-01-15' }],
              verified: true,
              origin: 'records',
            },
            {
              text: 'Active conditions (2): Type 2 diabetes mellitus (onset 2025), Essential hypertension (onset 2025).',
              sources: [{ resourceType: 'Condition', resourceId: 'opd1-cond-1', date: '2025-01-15' }],
              verified: true,
              origin: 'records',
            },
            {
              text: 'Active medications (2): Metformin 500 mg 1-0-1 after food; Telmisartan 40 mg OD',
              sources: [{ resourceType: 'MedicationRequest', resourceId: 'opd1-med-1', date: '2026-11-12' }],
              verified: true,
              origin: 'records',
            },
            {
              text: 'Visits: 26 in total, most recent on 2026-11-12',
              sources: [
                { resourceType: 'Encounter', resourceId: 'opd1-enc-26', date: '2026-11-12' },
                { resourceType: 'System', resourceId: 'RECORD COUNTS' },
              ],
              verified: true,
              origin: 'records',
            },
            {
              text: 'Serum Creatinine 1.82 mg/dL on 2026-11-12 (earlier: 1.74 on 2026-05-16, 1.68 on 2025-11-08)',
              sources: [
                { resourceType: 'Observation', resourceId: 'opd5-obs-cr-4', date: '2026-11-12' },
                { resourceType: 'Observation', resourceId: 'opd5-obs-cr-3', date: '2026-05-16' },
                { resourceType: 'Observation', resourceId: 'opd5-obs-cr-2', date: '2025-11-08' },
              ],
              verified: true,
              origin: 'records',
            },
            {
              text: '65-year-old male with Type 2 diabetes mellitus, Essential hypertension, and 26 visits.',
              sources: [
                { resourceType: 'Patient', resourceId: 'opd-patient-1', date: '1961-11-03' },
                { resourceType: 'System', resourceId: 'RECORD COUNTS' },
              ],
              verified: true,
              origin: 'ai',
            },
            {
              text: 'Uncited clinical note.',
              sources: [],
              verified: false,
              origin: 'ai',
            },
          ],
          sources: [
            { resourceType: 'AllergyIntolerance', resourceId: 'opd1-alg-1', date: '2025-01-15' },
            { resourceType: 'Encounter', resourceId: 'opd1-enc-26', date: '2026-11-12' },
          ],
          generatedBy: 'Ollama (llama3.1:8b)',
          grounded: true,
          disclaimer: 'AI-generated summary. Verify against the source records.',
          generatedAt: '2026-11-12T10:00:00Z',
          cached: false,
        },
      },
    });

    render(<AiSummaryPanel patientId={mockPatientId} />);

    const recordsBlock = await screen.findByTestId('records-facts-section');
    const latestResultsGroup = await screen.findByTestId('latest-results-group');
    const aiBlock = await screen.findByTestId('ai-overview-section');

    // "From the records" (including Visits and Latest results) must appear BEFORE "AI overview"
    expect(recordsBlock.compareDocumentPosition(aiBlock) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    expect(recordsBlock.contains(latestResultsGroup)).toBe(true);

    // "From the records" shows code-generated facts, Visits with Encounter + System count chips, Latest results, and NO AI label
    expect(within(recordsBlock).getByText('From the records')).toBeInTheDocument();
    expect(within(recordsBlock).getByText(/Allergy to Penicillin/i)).toBeInTheDocument();
    expect(within(recordsBlock).getByText(/Active medications \(2\): Metformin 500 mg 1-0-1 after food; Telmisartan 40 mg OD/)).toBeInTheDocument();
    expect(within(recordsBlock).getByText('Visits: 26 in total, most recent on 2026-11-12')).toBeInTheDocument();
    expect(within(recordsBlock).getByText('Encounter/opd1-enc-26 (2026-11-12)')).toBeInTheDocument();
    expect(within(recordsBlock).getByText('System count')).toBeInTheDocument();
    expect(within(recordsBlock).getByText('AllergyIntolerance/opd1-alg-1 (2025-01-15)')).toBeInTheDocument();
    expect(within(latestResultsGroup).getByText('Latest results')).toBeInTheDocument();
    expect(
      within(latestResultsGroup).getByText(
        'Serum Creatinine 1.82 mg/dL on 2026-11-12 (earlier: 1.74 on 2026-05-16, 1.68 on 2025-11-08)'
      )
    ).toBeInTheDocument();
    expect(within(latestResultsGroup).getByText('Observation/opd5-obs-cr-4 (2026-11-12)')).toBeInTheDocument();
    expect(within(recordsBlock).queryByText(/\bAI\b/i)).not.toBeInTheDocument();

    // "AI overview" contains disclaimer, AI intro statement, citation chips, Unverified badge, and feedback buttons
    expect(within(aiBlock).getByText('AI overview')).toBeInTheDocument();
    expect(within(aiBlock).getByText(/AI-generated summary\. Verify against the source records\./i)).toBeInTheDocument();
    expect(
      within(aiBlock).getByText('65-year-old male with Type 2 diabetes mellitus, Essential hypertension, and 26 visits.')
    ).toBeInTheDocument();
    expect(within(aiBlock).getByText('System count')).toBeInTheDocument();
    expect(within(aiBlock).getByText('Unverified')).toBeInTheDocument();
    expect(within(aiBlock).getByText(/Clinician verification \(AI overview\):/i)).toBeInTheDocument();
    expect(within(aiBlock).getByRole('button', { name: /Mark Accurate/i })).toBeInTheDocument();
    expect(within(aiBlock).getByRole('button', { name: /Mark Inaccurate/i })).toBeInTheDocument();
  });

  it('displays error message when generation fails or service returns 503', async () => {
    (api.post as any).mockRejectedValueOnce({ response: { status: 503, data: { error: 'Service Unavailable' } } });

    render(<AiSummaryPanel patientId={mockPatientId} />);
    await waitFor(() => expect(api.get).toHaveBeenCalledTimes(1));

    fireEvent.click(screen.getByRole('button', { name: /Generate Summary/i }));

    await waitFor(() => {
      expect(screen.getByText(/currently unavailable/i)).toBeInTheDocument();
    });
  });
});
