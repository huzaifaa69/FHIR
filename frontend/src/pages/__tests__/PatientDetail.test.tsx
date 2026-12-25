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
      if (url.endsWith('/conditions')) return Promise.resolve({ data: [] });
      if (url.endsWith('/allergies')) return Promise.resolve({ data: [] });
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

    // Empty allergies banner says "No allergy information recorded", never "No known allergies"
    expect(screen.getByTestId('allergy-banner')).toHaveTextContent('No allergy information recorded');
    expect(screen.queryByText(/No known allergies/i)).not.toBeInTheDocument();
  });

  it('displays prominent top allergy banner, Conditions and Allergies tabs, and verbatim medication dosage', async () => {
    (api.get as any).mockImplementation((url: string) => {
      if (url === '/api/patients/p-2') {
        return Promise.resolve({
          data: {
            id: 'p-2',
            fhirId: 'mock-patient-1',
            firstName: 'Ravi',
            lastName: 'Kumar',
            birthDate: '1972-08-20',
            gender: 'male',
            active: true,
          },
        });
      }
      if (url.endsWith('/encounters')) return Promise.resolve({ data: [] });
      if (url.endsWith('/observations')) return Promise.resolve({ data: [] });
      if (url.endsWith('/appointments')) return Promise.resolve({ data: [] });
      if (url.endsWith('/medications')) {
        return Promise.resolve({
          data: [
            {
              id: 'med-1',
              fhirId: 'mock-med-1',
              status: 'active',
              medicationCode: '860975',
              medicationDisplay: 'Metformin 500 MG',
              dosageInstruction: '1-0-1 after food',
              authoredOn: '2026-05-01T09:00:00Z',
            },
            {
              id: 'med-2',
              fhirId: 'mock-med-2',
              status: 'active',
              medicationCode: '313219',
              medicationDisplay: 'Telmisartan 40 MG',
              dosageInstruction: 'OD',
              authoredOn: '2026-05-01T09:00:00Z',
            },
          ],
        });
      }
      if (url.endsWith('/conditions')) {
        return Promise.resolve({
          data: [
            {
              id: 'cond-1',
              fhirId: 'mock-condition-1',
              code: '59621000',
              display: 'Essential hypertension',
              clinicalStatus: 'active',
              verificationStatus: 'confirmed',
              onsetDate: '2021-03-10T09:00:00Z',
              recordedDate: '2021-03-10T09:30:00Z',
            },
          ],
        });
      }
      if (url.endsWith('/allergies')) {
        return Promise.resolve({
          data: [
            {
              id: 'alg-1',
              fhirId: 'mock-allergy-1',
              substanceCode: '7980',
              substanceDisplay: 'Penicillin',
              clinicalStatus: 'active',
              criticality: 'high',
              reactionText: 'Hives (urticaria) (severe)',
              recordedDate: '2020-05-12T11:00:00Z',
            },
          ],
        });
      }
      return Promise.reject(new Error('Unexpected URL: ' + url));
    });

    render(
      <MemoryRouter initialEntries={['/patients/p-2']}>
        <Routes>
          <Route path="/patients/:id" element={<PatientDetail />} />
        </Routes>
      </MemoryRouter>
    );

    await waitFor(() => {
      expect(screen.getByText('Kumar, Ravi')).toBeInTheDocument();
    });

    // Prominent top allergy banner
    expect(screen.getByTestId('allergy-banner')).toHaveTextContent('Penicillin (high) — Hives (urticaria) (severe)');

    // Medications tab displays dosageInstruction verbatim
    fireEvent.click(screen.getByRole('tab', { name: /Medications/i }));
    await waitFor(() => {
      expect(screen.getByText('Metformin 500 MG')).toBeInTheDocument();
      expect(screen.getByText('Dosage: 1-0-1 after food')).toBeInTheDocument();
      expect(screen.getByText('Dosage: OD')).toBeInTheDocument();
    });

    // Conditions tab
    fireEvent.click(screen.getByRole('tab', { name: /Conditions/i }));
    await waitFor(() => {
      expect(screen.getByText('Essential hypertension')).toBeInTheDocument();
      expect(screen.getByText('confirmed')).toBeInTheDocument();
    });

    // Allergies tab
    fireEvent.click(screen.getByRole('tab', { name: /Allergies/i }));
    await waitFor(() => {
      expect(screen.getByText('Penicillin')).toBeInTheDocument();
      expect(screen.getByText('Reaction: Hives (urticaria) (severe)')).toBeInTheDocument();
    });
  });
});
