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

  it('renders initial state correctly', () => {
    render(<AiSummaryPanel patientId={mockPatientId} />);
    expect(screen.getByText('AI Patient Summary')).toBeInTheDocument();
  });

  it('displays loading state during generation', async () => {
    (api.post as any).mockImplementation(() => new Promise((resolve) => setTimeout(resolve, 100)));
    
    render(<AiSummaryPanel patientId={mockPatientId} />);
    const generateBtn = screen.getByRole('button', { name: /Generate Summary/i });
    fireEvent.click(generateBtn);
    
    expect(screen.getByRole('progressbar')).toBeInTheDocument();
    expect(generateBtn).toBeDisabled();
  });

  it('displays successful summary', async () => {
    const mockResponse = { data: { summary: 'Patient is doing well.', sources: [] } };
    (api.post as any).mockResolvedValue(mockResponse);
    
    render(<AiSummaryPanel patientId={mockPatientId} />);
    const generateBtn = screen.getByRole('button', { name: /Generate Summary/i });
    fireEvent.click(generateBtn);
    
    await waitFor(() => {
      expect(screen.getByText('Patient is doing well.')).toBeInTheDocument();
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
