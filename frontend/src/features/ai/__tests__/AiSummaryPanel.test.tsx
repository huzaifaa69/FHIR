import { render, screen, fireEvent, waitFor } from '@testing-library/react';
import AiSummaryPanel from '../AiSummaryPanel';
import api from '../../../api/axios';
import { vi } from 'vitest';

vi.mock('../../../api/axios');

describe('AiSummaryPanel', () => {
  const mockPatientId = 'test-patient-id';

  beforeEach(() => {
    vi.clearAllMocks();
  });

  it('renders initial state with mandatory clinical disclaimer', () => {
    render(<AiSummaryPanel patientId={mockPatientId} />);
    expect(screen.getByText('AI Patient Summary')).toBeInTheDocument();
    expect(screen.getByText(/AI-generated summary\. Verify against the source records\./i)).toBeInTheDocument();
  });

  it('displays loading state during generation', async () => {
    (api.post as any).mockImplementation(() => new Promise((resolve) => setTimeout(resolve, 100)));

    render(<AiSummaryPanel patientId={mockPatientId} />);
    const generateBtn = screen.getByRole('button', { name: /Generate Summary/i });
    fireEvent.click(generateBtn);

    expect(screen.getByRole('progressbar')).toBeInTheDocument();
    expect(generateBtn).toBeDisabled();
  });

  it('displays verified statements, Not in the record, unverified badge with tooltip, and submits accuracy feedback', async () => {
    const mockResponse = {
      data: {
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
        generatedAt: '2024-05-02T10:00:00Z',
      },
    };
    (api.post as any).mockResolvedValueOnce(mockResponse);
    (api.post as any).mockResolvedValueOnce({ data: { id: 'fb-1', accurate: true } });

    render(<AiSummaryPanel patientId={mockPatientId} />);
    fireEvent.click(screen.getByRole('button', { name: /Generate Summary/i }));

    await waitFor(() => {
      expect(screen.getByText('Blood pressure was 120 mmHg.')).toBeInTheDocument();
      expect(screen.getByText('Patient appears generally stable.')).toBeInTheDocument();
      expect(screen.getByText('Not in the record')).toBeInTheDocument();
      expect(screen.getAllByText('Observation/mock-obs-1 (2024-05-01)').length).toBeGreaterThanOrEqual(1);
    });

    // Exactly one Unverified badge (for the uncited statement, NOT for verified or Not in the record)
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

  it('renders System count chip for RECORD COUNTS source without Unverified badge', async () => {
    const mockResponse = {
      data: {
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
            text: 'Heart rate is 76 /min.',
            sources: [{ resourceType: 'Observation', resourceId: '7269', date: '2026-05-01' }],
            verified: true,
          },
        ],
        sources: [{ resourceType: 'Observation', resourceId: '7269', date: '2026-05-01' }],
        generatedBy: 'Ollama (llama3.1:8b)',
        grounded: true,
        disclaimer: 'AI-generated summary. Verify against the source records.',
        generatedAt: '2026-05-02T10:00:00Z',
      },
    };
    (api.post as any).mockResolvedValueOnce(mockResponse);

    render(<AiSummaryPanel patientId={mockPatientId} />);
    fireEvent.click(screen.getByRole('button', { name: /Generate Summary/i }));

    await waitFor(() => {
      expect(screen.getByText('Encounters shown: 20 of 35 total.')).toBeInTheDocument();
      expect(screen.getByText('System count')).toBeInTheDocument();
      expect(screen.getAllByText('Observation/7269 (2026-05-01)').length).toBeGreaterThanOrEqual(1);
    });

    expect(screen.queryByText(/System\/RECORD COUNTS/i)).not.toBeInTheDocument();
    expect(screen.queryByText('Unverified')).not.toBeInTheDocument();
  });

  it('renders Condition and AllergyIntolerance citation chips', async () => {
    const mockResponse = {
      data: {
        auditLogId: 'audit-789',
        patientId: mockPatientId,
        summary: '- Allergic to Penicillin [AllergyIntolerance/mock-allergy-1 | 2020-05-12].\n- Essential hypertension [Condition/mock-condition-1 | 2021-03-10].',
        statements: [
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
      },
    };
    (api.post as any).mockResolvedValueOnce(mockResponse);

    render(<AiSummaryPanel patientId={mockPatientId} />);
    fireEvent.click(screen.getByRole('button', { name: /Generate Summary/i }));

    await waitFor(() => {
      expect(screen.getByText('Allergic to Penicillin.')).toBeInTheDocument();
      expect(screen.getByText('Active condition: Essential hypertension.')).toBeInTheDocument();
      expect(screen.getAllByText('AllergyIntolerance/mock-allergy-1 (2020-05-12)').length).toBeGreaterThanOrEqual(1);
      expect(screen.getAllByText('Condition/mock-condition-1 (2021-03-10)').length).toBeGreaterThanOrEqual(1);
    });
  });

  it('displays error message on 503 unavailable', async () => {
    const mockError = { response: { status: 503, data: { error: 'Service Unavailable' } } };
    (api.post as any).mockRejectedValue(mockError);

    render(<AiSummaryPanel patientId={mockPatientId} />);
    const generateBtn = screen.getByRole('button', { name: /Generate Summary/i });
    fireEvent.click(generateBtn);

    await waitFor(() => {
      expect(screen.getByText(/currently unavailable/i)).toBeInTheDocument();
    });
  });
});
