import { describe, it, expect, vi, beforeEach } from 'vitest';
import { render, screen, fireEvent, waitFor } from '@testing-library/react';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import PatientDetail from '../PatientDetail';
import api from '../../api/axios';

vi.mock('../../api/axios');

describe('PatientDetail', () => {
  beforeEach(() => {
    vi.resetAllMocks();
  });

  it('loads and displays synced appointments in the Appointments tab', async () => {
    (api.get as any).mockImplementation((url: string) => {
      if (url === '/api/patients/p-1') {
        return Promise.resolve({
          data: {
            id: 'p-1',
            fhirId: 'mock-patient-1',
            firstName: 'John',
            lastName: 'Smith',
            birthDate: '1970-01-01',
            gender: 'male',
            active: true,
          },
        });
      }
      if (url.endsWith('/encounters')) return Promise.resolve({ data: [] });
      if (url.endsWith('/observations')) return Promise.resolve({ data: [] });
      if (url.endsWith('/medications')) return Promise.resolve({ data: [] });
      if (url.endsWith('/appointments')) {
        return Promise.resolve({
          data: [
            {
              id: 'appt-1',
              fhirId: 'mock-appt-1',
              status: 'booked',
              description: 'Cardiology Follow-up',
              startTime: '2026-05-15T14:00:00Z',
              endTime: '2026-05-15T14:30:00Z',
            },
          ],
        });
      }
      return Promise.reject(new Error('Unexpected URL: ' + url));
    });

    render(
      <MemoryRouter initialEntries={['/patients/p-1']}>
        <Routes>
          <Route path="/patients/:id" element={<PatientDetail />} />
        </Routes>
      </MemoryRouter>
    );

    await waitFor(() => {
      expect(screen.getByText('Smith, John')).toBeInTheDocument();
    });

    fireEvent.click(screen.getByRole('tab', { name: /Appointments/i }));

    await waitFor(() => {
      expect(screen.getByText('Cardiology Follow-up')).toBeInTheDocument();
      expect(screen.getByText('booked')).toBeInTheDocument();
    });
  });
});
