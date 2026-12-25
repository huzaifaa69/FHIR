import { describe, it, expect, vi, beforeEach } from 'vitest';
import { render, screen, fireEvent, waitFor } from '@testing-library/react';
import '@testing-library/jest-dom';
import PatientList from '../PatientList';
import { BrowserRouter } from 'react-router-dom';
import api from '../../api/axios';

vi.mock('../../api/axios');
vi.mock('react-router-dom', async () => {
  const actual = await vi.importActual('react-router-dom');
  return {
    ...actual,
    useNavigate: () => vi.fn(),
  };
});

describe('PatientList Component', () => {
  beforeEach(() => {
    vi.resetAllMocks();
  });

  it('renders and calls bulk sync endpoint on Sync Master button click', async () => {
    (api.get as any).mockResolvedValueOnce({
      data: {
        content: [],
        totalElements: 0,
      },
    });

    render(
      <BrowserRouter>
        <PatientList />
      </BrowserRouter>
    );

    await waitFor(() => {
      expect(screen.getByText('No patients found.')).toBeInTheDocument();
    });

    (api.post as any).mockResolvedValueOnce({
      data: { synced: 5 },
    });

    (api.get as any).mockResolvedValueOnce({
      data: {
        content: [
          {
            id: '1',
            fhirId: 'opd-patient-1',
            firstName: 'Rameshwar',
            lastName: 'Kulkarni',
            birthDate: '1968-04-14',
            gender: 'male',
            active: true,
            allergyCount: 1,
            highCriticalityAllergyCount: 1,
            lastVisitDate: '2026-12-10T09:30:00Z',
          },
        ],
        totalElements: 1,
      },
    });

    const syncButton = screen.getByRole('button', { name: /Sync Master Patient Index/i });
    fireEvent.click(syncButton);

    expect(screen.getByRole('button', { name: /Syncing.../i })).toBeInTheDocument();

    await waitFor(() => {
      expect(api.post).toHaveBeenCalledWith('/api/patients/sync');
      expect(screen.getByText('Successfully synced 5 patients.')).toBeInTheDocument();
      expect(screen.getByText('Kulkarni, Rameshwar')).toBeInTheDocument();
      expect(screen.getByText('1 allergy (high)')).toBeInTheDocument();
    });
  });

  it('searches patients by name and displays friendly empty search state', async () => {
    (api.get as any)
      .mockResolvedValueOnce({
        data: {
          content: [
            {
              id: 'p2',
              fhirId: 'opd-patient-2',
              firstName: 'Kavitha',
              lastName: 'Nallamothu',
              birthDate: '1981-09-22',
              gender: 'female',
              active: true,
              allergyCount: 0,
              highCriticalityAllergyCount: 0,
              lastVisitDate: null,
            },
          ],
          totalElements: 1,
        },
      })
      .mockResolvedValueOnce({
        data: {
          content: [],
          totalElements: 0,
        },
      });

    render(
      <BrowserRouter>
        <PatientList />
      </BrowserRouter>
    );

    await waitFor(() => {
      expect(screen.getByText('Nallamothu, Kavitha')).toBeInTheDocument();
      expect(screen.getByText('0 recorded')).toBeInTheDocument();
      expect(screen.getByText('No visits')).toBeInTheDocument();
    });

    const searchInput = screen.getByLabelText(/Search patients by name or patient ID/i);
    fireEvent.change(searchInput, { target: { value: 'Nonexistent' } });

    await waitFor(() => {
      expect(api.get).toHaveBeenLastCalledWith(expect.stringContaining('search=Nonexistent'));
      expect(screen.getByText(/No patients match/i)).toBeInTheDocument();
    });
  });

  it('displays friendly restricted-access message on 403 response', async () => {
    (api.get as any).mockRejectedValueOnce({
      response: { status: 403, data: { message: 'Access Denied' } },
    });

    render(
      <BrowserRouter>
        <PatientList />
      </BrowserRouter>
    );

    await waitFor(() => {
      expect(screen.getByTestId('clinical-access-restricted')).toHaveTextContent(
        /Clinical Access Restricted/i
      );
    });
  });
});
