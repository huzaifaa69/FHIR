import { describe, it, expect, vi, beforeEach } from 'vitest';
import { render, screen, fireEvent, waitFor } from '@testing-library/react';
import '@testing-library/jest-dom';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import PatientDetail from '../PatientDetail';
import api from '../../api/axios';

vi.mock('../../api/axios');

describe('PatientDetail', () => {
  beforeEach(() => {
    vi.resetAllMocks();
  });

  it('displays demographic header, empty allergy wording, six tabs, and synced appointments', async () => {
    (api.get as any).mockImplementation((url: string) => {
      if (url === '/api/patients/p-1') {
        return Promise.resolve({
          data: {
            id: 'p-1',
            fhirId: 'opd-patient-2',
            firstName: 'Kavitha',
            lastName: 'Nallamothu',
            birthDate: '1981-09-22',
            gender: 'female',
            active: true,
          },
        });
      }
      if (url.endsWith('/encounters')) return Promise.resolve({ data: [] });
      if (url.endsWith('/observations')) return Promise.resolve({ data: [] });
      if (url.endsWith('/medications')) return Promise.resolve({ data: [] });
      if (url.endsWith('/conditions')) return Promise.resolve({ data: [] });
      if (url.endsWith('/allergies')) return Promise.resolve({ data: [] });
      if (url.endsWith('/ai/summary/status')) {
        return Promise.resolve({ data: { status: 'idle', cached: false } });
      }
      if (url.endsWith('/appointments')) {
        return Promise.resolve({
          data: [
            {
              id: 'appt-1',
              fhirId: 'opd2-appt-2',
              status: 'booked',
              description: 'TSH Repeat & Thyroid Review',
              startTime: '2026-12-28T10:30:00Z',
              endTime: '2026-12-28T10:50:00Z',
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
      expect(screen.getByText('Nallamothu, Kavitha')).toBeInTheDocument();
    });

    // Header shows age, sex, and Patient ID
    const header = screen.getByTestId('patient-header');
    expect(header).toHaveTextContent(/Age:/i);
    expect(header).toHaveTextContent(/Sex: Female/i);
    expect(header).toHaveTextContent(/Patient ID: opd-patient-2/i);

    // Empty allergies banner says "No allergy information recorded", never "No known allergies"
    expect(screen.getByTestId('allergy-banner')).toHaveTextContent('No allergy information recorded');
    expect(screen.queryByText(/No known allergies/i)).not.toBeInTheDocument();

    // All six clinical tabs exist in order
    expect(screen.getByRole('tab', { name: /^Summary/i })).toBeInTheDocument();
    expect(screen.getByRole('tab', { name: /Conditions/i })).toBeInTheDocument();
    expect(screen.getByRole('tab', { name: /Visits/i })).toBeInTheDocument();
    expect(screen.getByRole('tab', { name: /Vitals and Labs/i })).toBeInTheDocument();
    expect(screen.getByRole('tab', { name: /Medications/i })).toBeInTheDocument();
    expect(screen.getByRole('tab', { name: /Appointments/i })).toBeInTheDocument();

    fireEvent.click(screen.getByRole('tab', { name: /Appointments/i }));
    await waitFor(() => {
      expect(screen.getByText('TSH Repeat & Thyroid Review')).toBeInTheDocument();
      expect(screen.getByText('booked')).toBeInTheDocument();
    });
  });

  it('displays red high-criticality allergy chip, trend charts, verbatim dosages, and conditions', async () => {
    (api.get as any).mockImplementation((url: string) => {
      if (url === '/api/patients/p-2') {
        return Promise.resolve({
          data: {
            id: 'p-2',
            fhirId: 'opd-patient-1',
            firstName: 'Rameshwar',
            lastName: 'Kulkarni',
            birthDate: '1968-04-14',
            gender: 'male',
            active: true,
          },
        });
      }
      if (url.endsWith('/ai/summary/status')) {
        return Promise.resolve({ data: { status: 'idle', cached: false } });
      }
      if (url.endsWith('/encounters')) {
        return Promise.resolve({
          data: [
            {
              id: 'enc-1',
              fhirId: 'opd1-enc-5',
              status: 'finished',
              classCode: 'AMB',
              startTime: '2026-12-10T09:30:00Z',
              endTime: '2026-12-10T09:50:00Z',
            },
          ],
        });
      }
      if (url.endsWith('/observations')) {
        return Promise.resolve({
          data: [
            {
              id: 'obs-1',
              fhirId: 'opd1-obs-hba1c-1',
              category: 'laboratory',
              code: '4548-4',
              codeDisplay: 'Hemoglobin A1c',
              value: '8.6',
              unit: '%',
              effectiveTime: '2025-12-10T09:35:00Z',
            },
            {
              id: 'obs-2',
              fhirId: 'opd1-obs-hba1c-4',
              category: 'laboratory',
              code: '4548-4',
              codeDisplay: 'Hemoglobin A1c',
              value: '7.2',
              unit: '%',
              effectiveTime: '2026-12-10T09:35:00Z',
            },
          ],
        });
      }
      if (url.endsWith('/appointments')) return Promise.resolve({ data: [] });
      if (url.endsWith('/medications')) {
        return Promise.resolve({
          data: [
            {
              id: 'med-1',
              fhirId: 'opd1-med-1',
              status: 'active',
              medicationCode: '860975',
              medicationDisplay: 'Metformin 500 MG',
              dosageInstruction: '1-0-1 after food',
              authoredOn: '2026-05-01T09:00:00Z',
            },
            {
              id: 'med-2',
              fhirId: 'opd1-med-2',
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
              fhirId: 'opd1-cond-2',
              code: '59621000',
              display: 'Essential hypertension',
              clinicalStatus: 'active',
              verificationStatus: 'confirmed',
              onsetDate: '2025-01-15T09:00:00Z',
              recordedDate: '2025-01-15T09:15:00Z',
            },
          ],
        });
      }
      if (url.endsWith('/allergies')) {
        return Promise.resolve({
          data: [
            {
              id: 'alg-2',
              fhirId: 'opd8-alg-2',
              substanceCode: '10180',
              substanceDisplay: 'Sulfamethoxazole',
              clinicalStatus: 'active',
              criticality: 'low',
              reactionText: 'Skin rash',
              recordedDate: '2025-02-05T10:20:00Z',
            },
            {
              id: 'alg-3',
              fhirId: 'opd8-alg-3',
              substanceCode: '3355',
              substanceDisplay: 'Diclofenac',
              clinicalStatus: 'active',
              criticality: 'low',
              reactionText: 'Gastric irritation',
              recordedDate: '2025-08-10T11:20:00Z',
            },
            {
              id: 'alg-1',
              fhirId: 'opd1-alg-1',
              substanceCode: '7980',
              substanceDisplay: 'Penicillin',
              clinicalStatus: 'active',
              criticality: 'high',
              reactionText: 'Generalized skin rash and hives',
              recordedDate: '2025-01-15T09:20:00Z',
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
      expect(screen.getByText('Kulkarni, Rameshwar')).toBeInTheDocument();
    });

    // High-criticality red allergy chip renders FIRST even if older, followed by newer low-criticality then older low
    const highChip = screen.getByTestId('allergy-chip-high');
    expect(highChip).toHaveTextContent('Penicillin (high) — Generalized skin rash and hives');
    const bannerChips = screen
      .getByTestId('allergy-banner')
      .querySelectorAll('[data-testid^="allergy-chip-"]');
    expect(bannerChips).toHaveLength(3);
    expect(bannerChips[0]).toHaveTextContent('Penicillin (high)');
    expect(bannerChips[1]).toHaveTextContent('Diclofenac (low)');
    expect(bannerChips[2]).toHaveTextContent('Sulfamethoxazole (low)');

    // Conditions tab
    fireEvent.click(screen.getByRole('tab', { name: /Conditions/i }));
    await waitFor(() => {
      expect(screen.getByText('Essential hypertension')).toBeInTheDocument();
      expect(screen.getByText('confirmed')).toBeInTheDocument();
    });

    // Visits tab translates AMB to Ambulatory (outpatient visit)
    fireEvent.click(screen.getByRole('tab', { name: /Visits/i }));
    await waitFor(() => {
      expect(screen.getByText('Ambulatory (outpatient visit)')).toBeInTheDocument();
    });

    // Vitals and Labs tab displays repeated-measure inline SVG trend chart
    fireEvent.click(screen.getByRole('tab', { name: /Vitals and Labs/i }));
    await waitFor(() => {
      expect(screen.getByTestId('trend-chart-4548-4')).toHaveTextContent('Latest: 7.2 %');
    });

    // Medications tab displays dosageInstruction verbatim
    fireEvent.click(screen.getByRole('tab', { name: /Medications/i }));
    await waitFor(() => {
      expect(screen.getByText('Metformin 500 MG')).toBeInTheDocument();
      expect(screen.getByText('Dosage: 1-0-1 after food')).toBeInTheDocument();
      expect(screen.getByText('Dosage: OD')).toBeInTheDocument();
    });
  });

  it('displays dedicated 403 Access Denied alert for unassigned patients', async () => {
    (api.get as any).mockRejectedValue({
      response: { status: 403, data: { message: 'Forbidden' } },
    });

    render(
      <MemoryRouter initialEntries={['/patients/unassigned-id']}>
        <Routes>
          <Route path="/patients/:id" element={<PatientDetail />} />
        </Routes>
      </MemoryRouter>
    );

    await waitFor(() => {
      expect(screen.getByTestId('access-denied-alert')).toHaveTextContent(/Access Denied \(403\)/i);
    });
  });

  it('displays Patient Consent Required screen when pilot consent is missing and allows recording consent', async () => {
    let consented = false;
    (api.get as any).mockImplementation((url: string) => {
      if (!consented) {
        return Promise.reject({
          response: {
            status: 403,
            data: {
              code: 'CONSENT_REQUIRED',
              message: 'Patient consent must be recorded before viewing clinical details or generating an AI summary.',
            },
          },
        });
      }
      if (url === '/api/patients/p-consent') {
        return Promise.resolve({
          data: {
            id: 'p-consent',
            fhirId: 'opd-patient-1',
            firstName: 'Rameshwar',
            lastName: 'Kulkarni',
            birthDate: '1968-04-14',
            gender: 'male',
            active: true,
          },
        });
      }
      if (url.endsWith('/consent')) {
        return Promise.resolve({ data: { patientId: 'p-consent', consentRecorded: true } });
      }
      if (url.endsWith('/ai/summary/status')) {
        return Promise.resolve({ data: { status: 'idle', cached: false } });
      }
      return Promise.resolve({ data: [] });
    });

    (api.put as any).mockImplementationOnce(() => {
      consented = true;
      return Promise.resolve({
        data: { patientId: 'p-consent', consentRecorded: true, note: 'Signed form #12' },
      });
    });

    render(
      <MemoryRouter initialEntries={['/patients/p-consent']}>
        <Routes>
          <Route path="/patients/:id" element={<PatientDetail />} />
        </Routes>
      </MemoryRouter>
    );

    await waitFor(() => {
      expect(screen.getByTestId('consent-required-alert')).toHaveTextContent(/Patient Consent Required/i);
    });

    fireEvent.click(screen.getByRole('button', { name: /Record Consent/i }));
    fireEvent.change(screen.getByLabelText(/Consent Note/i), { target: { value: 'Signed form #12' } });
    fireEvent.click(screen.getByRole('button', { name: /Save Consent/i }));

    await waitFor(() => {
      expect(api.put).toHaveBeenCalledWith('/api/patients/p-consent/consent', {
        consentRecorded: true,
        note: 'Signed form #12',
      });
      expect(screen.getByText('Kulkarni, Rameshwar')).toBeInTheDocument();
    });
  });
});
