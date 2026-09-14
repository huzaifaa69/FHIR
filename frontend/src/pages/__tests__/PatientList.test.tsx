import { describe, it, expect, vi, beforeEach } from 'vitest';
import { render, screen, fireEvent, waitFor } from '@testing-library/react';
import '@testing-library/jest-dom';
import PatientList from '../PatientList';
import { BrowserRouter } from 'react-router-dom';
import api from '../../api/axios';

// Mock the API and React Router
vi.mock('../../api/axios');
vi.mock('react-router-dom', async () => {
  const actual = await vi.importActual('react-router-dom');
  return {
    ...actual,
    useNavigate: () => vi.fn()
  };
});

describe('PatientList Component', () => {
  beforeEach(() => {
    vi.resetAllMocks();
  });

  it('renders and calls bulk sync endpoint on Sync Master button click', async () => {
    // Setup initial fetch mock
    (api.get as any).mockResolvedValueOnce({
      data: {
        content: [],
        totalElements: 0
      }
    });

    render(
      <BrowserRouter>
        <PatientList />
      </BrowserRouter>
    );

    // Wait for initial render to finish fetching
    await waitFor(() => {
      expect(screen.getByText('No patients found.')).toBeInTheDocument();
    });

    // Mock the bulk sync response
    (api.post as any).mockResolvedValueOnce({
      data: { synced: 5 }
    });

    // Mock the re-fetch
    (api.get as any).mockResolvedValueOnce({
      data: {
        content: [
          { id: '1', fhirId: '123', firstName: 'John', lastName: 'Doe', birthDate: '1990-01-01', gender: 'male', active: true }
        ],
        totalElements: 1
      }
    });

    const syncButton = screen.getByRole('button', { name: /Sync Master Patient Index/i });
    expect(syncButton).toBeInTheDocument();

    // Click the button
    fireEvent.click(syncButton);

    // Should show syncing state
    expect(screen.getByRole('button', { name: /Syncing.../i })).toBeInTheDocument();

    // Verify API calls
    await waitFor(() => {
      expect(api.post).toHaveBeenCalledWith('/api/patients/sync');
      expect(screen.getByText('Successfully synced 5 patients.')).toBeInTheDocument();
      expect(screen.getByText('Doe, John')).toBeInTheDocument(); // Verifies re-fetch worked
    });
  });
});
