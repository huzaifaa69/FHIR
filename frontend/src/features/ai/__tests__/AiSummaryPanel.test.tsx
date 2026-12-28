import { render, screen, fireEvent, waitFor, act, within } from '@testing-library/react';
import AiSummaryPanel, { EXAMPLE_QUESTIONS } from '../AiSummaryPanel';
import api from '../../../api/axios';
import { vi } from 'vitest';

vi.mock('../../../api/axios');

describe('AiSummaryPanel', () => {
  const mockPatientId = 'test-patient-id';

  const sampleSnapshotSummary = {
    auditLogId: 'audit-snapshot',
    patientId: mockPatientId,
    summary: '58-year-old male with Type 2 diabetes mellitus and Essential hypertension',
    statements: [
      {
        text: '58-year-old male with Type 2 diabetes mellitus and Essential hypertension',
        sources: [
          { resourceType: 'Patient', resourceId: 'opd-patient-1', date: '1968-05-12' },
          { resourceType: 'Condition', resourceId: 'opd1-cond-1', date: '2025-01-15' },
          { resourceType: 'Condition', resourceId: 'opd1-cond-2', date: '2025-01-15' },
        ],
        verified: true,
        origin: 'records' as const,
      },
      {
        text: 'Allergy to Penicillin (high criticality) — Generalized skin rash and hives.',
        sources: [{ resourceType: 'AllergyIntolerance', resourceId: 'opd1-alg-1', date: '2025-01-15' }],
        verified: true,
        origin: 'records' as const,
      },
      {
        text: 'Active conditions (2): Type 2 diabetes mellitus (onset 2025), Essential hypertension (onset 2025).',
        sources: [
          { resourceType: 'Condition', resourceId: 'opd1-cond-1', date: '2025-01-15' },
          { resourceType: 'Condition', resourceId: 'opd1-cond-2', date: '2025-01-15' },
        ],
        verified: true,
        origin: 'records' as const,
      },
      {
        text: 'Active medications (2): Metformin 500 mg 1-0-1 after food; Telmisartan 40 mg OD',
        sources: [{ resourceType: 'MedicationRequest', resourceId: 'opd1-med-1', date: '2026-11-12' }],
        verified: true,
        origin: 'records' as const,
      },
      {
        text: 'Visits: 26 in total, most recent on 2026-11-12',
        sources: [
          { resourceType: 'Encounter', resourceId: 'opd1-enc-26', date: '2026-11-12' },
          { resourceType: 'System', resourceId: 'RECORD COUNTS' },
        ],
        verified: true,
        origin: 'records' as const,
      },
      {
        text: 'Hemoglobin A1c 7.2 % on 2026-11-18 (earlier: 7.6 on 2026-07-10, 8.1 on 2026-03-04)',
        sources: [
          { resourceType: 'Observation', resourceId: 'opd1-obs-a1c-4', date: '2026-11-18' },
          { resourceType: 'Observation', resourceId: 'opd1-obs-a1c-3', date: '2026-07-10' },
          { resourceType: 'Observation', resourceId: 'opd1-obs-a1c-2', date: '2026-03-04' },
        ],
        verified: true,
        origin: 'records' as const,
      },
    ],
    sources: [
      { resourceType: 'Patient', resourceId: 'opd-patient-1', date: '1968-05-12' },
      { resourceType: 'AllergyIntolerance', resourceId: 'opd1-alg-1', date: '2025-01-15' },
    ],
    generatedBy: 'Records snapshot',
    grounded: true,
    disclaimer: 'AI-generated summary. Verify against the source records.',
    generatedAt: '2026-11-18T10:00:00Z',
    cached: true,
  };

  beforeEach(() => {
    vi.resetAllMocks();
    vi.useRealTimers();
    (api.get as any).mockResolvedValue({
      data: { status: 'ready', cached: true, summary: sampleSnapshotSummary },
    });
  });

  afterEach(() => {
    vi.useRealTimers();
  });

  it('renders Patient snapshot (with intro, visits, latest results) and Ask the AI box with 4 clickable example questions', async () => {
    render(<AiSummaryPanel patientId={mockPatientId} />);

    const snapshotBlock = await screen.findByTestId('patient-snapshot-section');
    const latestResultsGroup = await screen.findByTestId('latest-results-group');
    const askBlock = await screen.findByTestId('ask-ai-section');

    // Patient snapshot appears before Ask the AI about this patient
    expect(snapshotBlock.compareDocumentPosition(askBlock) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    expect(snapshotBlock.contains(latestResultsGroup)).toBe(true);

    // Renamed section title — no "From the records" and no empty "AI overview" block
    expect(within(snapshotBlock).getByText('Patient snapshot')).toBeInTheDocument();
    expect(screen.queryByText('From the records')).not.toBeInTheDocument();
    expect(screen.queryByText('AI overview')).not.toBeInTheDocument();
    expect(within(snapshotBlock).queryByText(/\bAI\b/i)).not.toBeInTheDocument();

    // Code-generated intro at top with Patient + Condition chips
    expect(
      within(snapshotBlock).getByText('58-year-old male with Type 2 diabetes mellitus and Essential hypertension')
    ).toBeInTheDocument();
    expect(within(snapshotBlock).getByText('Patient/opd-patient-1 (1968-05-12)')).toBeInTheDocument();
    expect(within(snapshotBlock).getAllByText('Condition/opd1-cond-1 (2025-01-15)').length).toBeGreaterThanOrEqual(1);
    expect(within(snapshotBlock).getByText(/Allergy to Penicillin/i)).toBeInTheDocument();
    expect(within(snapshotBlock).getByText(/Active medications \(2\): Metformin 500 mg 1-0-1 after food; Telmisartan 40 mg OD/)).toBeInTheDocument();
    expect(within(snapshotBlock).getByText('Visits: 26 in total, most recent on 2026-11-12')).toBeInTheDocument();
    expect(within(snapshotBlock).getByText('System count')).toBeInTheDocument();
    expect(within(snapshotBlock).getByText('From cache')).toBeInTheDocument();

    expect(within(latestResultsGroup).getByText('Latest results')).toBeInTheDocument();
    expect(
      within(latestResultsGroup).getByText(
        'Hemoglobin A1c 7.2 % on 2026-11-18 (earlier: 7.6 on 2026-07-10, 8.1 on 2026-03-04)'
      )
    ).toBeInTheDocument();

    // Ask the AI box renders all 4 exact example questions
    expect(within(askBlock).getByText('Ask the AI about this patient')).toBeInTheDocument();
    expect(EXAMPLE_QUESTIONS).toHaveLength(4);
    for (const q of EXAMPLE_QUESTIONS) {
      expect(within(askBlock).getByText(q)).toBeInTheDocument();
    }
  });

  it('auto-fetches code-generated snapshot when initial status is idle and supports Refresh', async () => {
    (api.get as any).mockResolvedValueOnce({ data: { status: 'idle', cached: false } });
    (api.post as any)
      .mockResolvedValueOnce({
        data: { status: 'ready', cached: false, summary: { ...sampleSnapshotSummary, cached: false } },
      })
      .mockResolvedValueOnce({
        data: { status: 'ready', cached: false, summary: { ...sampleSnapshotSummary, cached: false } },
      });

    render(<AiSummaryPanel patientId={mockPatientId} />);

    await waitFor(() => {
      expect(api.post).toHaveBeenCalledWith(`/api/patients/${mockPatientId}/ai/summary/start`, {});
      expect(
        screen.getByText('58-year-old male with Type 2 diabetes mellitus and Essential hypertension')
      ).toBeInTheDocument();
    });

    fireEvent.click(screen.getByRole('button', { name: /Refresh/i }));

    await waitFor(() => {
      expect(api.post).toHaveBeenCalledWith(`/api/patients/${mockPatientId}/ai/summary/start`, {
        regenerate: true,
      });
    });
  });

  it('submits clickable example question, polls async answer, renders disclaimer, scope note, citations, Unverified badge, and feedback', async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true });
    const nowIso = new Date().toISOString();
    const exampleQ = 'What is the latest HbA1c and earlier values?';

    (api.get as any)
      .mockResolvedValueOnce({ data: { status: 'ready', cached: true, summary: sampleSnapshotSummary } }) // mount snapshot
      .mockResolvedValueOnce({
        data: {
          status: 'ready',
          cached: false,
          generatedAt: '2026-11-18T10:05:00Z',
          summary: {
            auditLogId: 'audit-q-123',
            patientId: mockPatientId,
            summary: '- Latest Hemoglobin A1c is 7.2 % on 2026-11-18.',
            statements: [
              ...sampleSnapshotSummary.statements,
              {
                text: 'Latest Hemoglobin A1c is 7.2 % on 2026-11-18.',
                sources: [{ resourceType: 'Observation', resourceId: 'opd1-obs-a1c-4', date: '2026-11-18' }],
                verified: true,
                origin: 'ai',
              },
              {
                text: 'Patient reports mild occasional dizziness.',
                sources: [],
                verified: false,
                origin: 'ai',
              },
              {
                text: 'No',
                sources: [],
                verified: false,
                origin: 'ai',
              },
              {
                text: 'Not in the record',
                sources: [],
                verified: true,
                origin: 'ai',
              },
            ],
            sources: [{ resourceType: 'Observation', resourceId: 'opd1-obs-a1c-4', date: '2026-11-18' }],
            generatedBy: 'Ollama (llama3.1:8b)',
            grounded: true,
            disclaimer: 'AI-generated summary. Verify against the source records.',
            generatedAt: '2026-11-18T10:05:00Z',
            cached: false,
          },
        },
      });

    (api.post as any)
      .mockResolvedValueOnce({ data: { status: 'pending', cached: false, startedAt: nowIso } }) // /start question
      .mockResolvedValueOnce({ data: { id: 'fb-1', accurate: true } }); // /feedback

    render(<AiSummaryPanel patientId={mockPatientId} />);
    await screen.findByTestId('patient-snapshot-section');

    // Click example question chip
    fireEvent.click(screen.getByText(exampleQ));

    await waitFor(() => {
      expect(api.post).toHaveBeenCalledWith(`/api/patients/${mockPatientId}/ai/summary/start`, {
        question: exampleQ,
      });
      expect(
        screen.getByText(/Answering question \(can take a few minutes on this computer\)\.\.\./i)
      ).toBeInTheDocument();
      expect(screen.getByText(/Elapsed:/i)).toBeInTheDocument();
    });

    // Patient snapshot remains visible while question is pending
    expect(
      screen.getByText('58-year-old male with Type 2 diabetes mellitus and Essential hypertension')
    ).toBeInTheDocument();

    await act(async () => {
      await vi.advanceTimersByTimeAsync(3100);
    });

    const answerBlock = await screen.findByTestId('ai-answer-section');
    expect(within(answerBlock).getByText(`Question: ${exampleQ}`)).toBeInTheDocument();
    expect(within(answerBlock).getByTestId('answer-origin-label')).toHaveTextContent(
      'Written by the AI (check the sources)'
    );
    expect(within(answerBlock).getByTestId('ai-generated-banner')).toHaveTextContent(
      /AI-generated summary\. Verify against the source records\./i
    );
    expect(within(answerBlock).queryByTestId('code-routed-note')).not.toBeInTheDocument();
    expect(within(answerBlock).getByText('Latest Hemoglobin A1c is 7.2 % on 2026-11-18.')).toBeInTheDocument();
    expect(within(answerBlock).getByText('Patient reports mild occasional dizziness.')).toBeInTheDocument();
    // Bare uncited "No" is defensively rendered as "Not in the record", never bare "No"
    expect(within(answerBlock).queryByText(/^No$/)).not.toBeInTheDocument();
    expect(within(answerBlock).getAllByText('Not in the record')).toHaveLength(2);
    expect(within(answerBlock).getByText('Observation/opd1-obs-a1c-4 (2026-11-18)')).toBeInTheDocument();

    // Visible scope note under every question answer
    expect(within(answerBlock).getByTestId('question-scope-note')).toHaveTextContent(
      'Answers use the most recent records plus all readings of any test named in the question.'
    );

    // Exactly one Unverified badge with tooltip label
    const unverifiedBadges = within(answerBlock).getAllByText('Unverified');
    expect(unverifiedBadges).toHaveLength(1);
    expect(
      within(answerBlock).getByLabelText('Unverified: No matching source record. Check manually.')
    ).toBeInTheDocument();

    // Submit Accurate feedback
    fireEvent.click(within(answerBlock).getByRole('button', { name: /Mark Accurate/i }));
    await waitFor(() => {
      expect(api.post).toHaveBeenCalledWith(`/api/patients/${mockPatientId}/ai/summary/feedback`, {
        auditLogId: 'audit-q-123',
        accurate: true,
      });
      expect(screen.getByText(/Feedback saved: marked as accurate/i)).toBeInTheDocument();
    });
  });

  it('displays immediate code-routed answer for allergies question without waiting for LLM', async () => {
    const q = 'Does the patient have any drug allergies?';
    (api.post as any).mockResolvedValueOnce({
      data: {
        status: 'ready',
        cached: false,
        summary: {
          auditLogId: 'audit-routed-1',
          patientId: mockPatientId,
          summary: 'Allergy to Penicillin (high criticality) — Generalized skin rash and hives.',
          statements: [
            ...sampleSnapshotSummary.statements,
            {
              text: 'Allergy to Penicillin (high criticality) — Generalized skin rash and hives.',
              sources: [{ resourceType: 'AllergyIntolerance', resourceId: 'opd1-alg-1', date: '2025-01-15' }],
              verified: true,
              origin: 'ai',
            },
          ],
          sources: [{ resourceType: 'AllergyIntolerance', resourceId: 'opd1-alg-1', date: '2025-01-15' }],
          generatedBy: 'Records lookup (code-routed)',
          grounded: true,
          disclaimer: 'AI-generated summary. Verify against the source records.',
          generatedAt: '2026-11-18T10:02:00Z',
          cached: false,
        },
      },
    });

    render(<AiSummaryPanel patientId={mockPatientId} />);
    await screen.findByTestId('patient-snapshot-section');

    fireEvent.click(screen.getByText(q));

    const answerBlock = await screen.findByTestId('ai-answer-section');
    expect(within(answerBlock).getByTestId('answer-origin-label')).toHaveTextContent(
      'Looked up from the records'
    );
    expect(within(answerBlock).getByTestId('code-routed-note')).toHaveTextContent(
      'Looked up directly from the records. Verify against the source records.'
    );
    expect(within(answerBlock).queryByTestId('ai-generated-banner')).not.toBeInTheDocument();
    expect(within(answerBlock).queryByText(/AI-generated summary/i)).not.toBeInTheDocument();
    expect(
      within(answerBlock).getByText('Allergy to Penicillin (high criticality) — Generalized skin rash and hives.')
    ).toBeInTheDocument();
    expect(within(answerBlock).getByText('AllergyIntolerance/opd1-alg-1 (2025-01-15)')).toBeInTheDocument();
    expect(within(answerBlock).getByText('Source: Records lookup (code-routed)')).toBeInTheDocument();
    expect(within(answerBlock).getByTestId('question-scope-note')).toHaveTextContent(
      'Answers use the most recent records plus all readings of any test named in the question.'
    );
    expect(within(answerBlock).getByRole('button', { name: /Mark Accurate/i })).toBeInTheDocument();
    expect(within(answerBlock).getByRole('button', { name: /Mark Inaccurate/i })).toBeInTheDocument();
    expect(within(answerBlock).queryByText('Unverified')).not.toBeInTheDocument();
  });

  it('displays 503 error inside Ask the AI section while keeping Patient snapshot intact', async () => {
    (api.post as any).mockRejectedValueOnce({
      response: { status: 503, data: { error: 'Service Unavailable' } },
    });

    render(<AiSummaryPanel patientId={mockPatientId} />);
    await screen.findByTestId('patient-snapshot-section');

    fireEvent.click(screen.getByText('What is the latest HbA1c and earlier values?'));

    await waitFor(() => {
      expect(screen.getByText(/currently unavailable/i)).toBeInTheDocument();
    });
    // Patient snapshot stays visible above
    expect(
      screen.getByText('58-year-old male with Type 2 diabetes mellitus and Essential hypertension')
    ).toBeInTheDocument();
  });
});
