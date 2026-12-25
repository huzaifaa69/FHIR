import { describe, it, expect } from 'vitest';
import { render, screen } from '@testing-library/react';
import '@testing-library/jest-dom';
import ObservationTrendCharts from '../ObservationTrendCharts';
import type { Observation } from '../../types';

describe('ObservationTrendCharts', () => {
  it('renders inline SVG trend charts for repeated HbA1c, BP, TSH, and Creatinine without normal/abnormal labels', () => {
    const observations: Observation[] = [
      {
        id: 'o1',
        fhirId: 'obs-hba1c-1',
        category: 'laboratory',
        code: '4548-4',
        codeDisplay: 'Hemoglobin A1c',
        value: '8.6',
        unit: '%',
        effectiveTime: '2025-12-10T09:35:00Z',
      },
      {
        id: 'o2',
        fhirId: 'obs-hba1c-2',
        category: 'laboratory',
        code: '4548-4',
        codeDisplay: 'Hemoglobin A1c',
        value: '7.2',
        unit: '%',
        effectiveTime: '2026-12-10T09:35:00Z',
      },
      {
        id: 'o3',
        fhirId: 'obs-bp-1',
        category: 'vital-signs',
        code: '85354-9',
        codeDisplay: 'Blood pressure',
        value: '148/92',
        unit: 'mmHg',
        effectiveTime: '2025-12-10T09:32:00Z',
      },
      {
        id: 'o4',
        fhirId: 'obs-bp-2',
        category: 'vital-signs',
        code: '85354-9',
        codeDisplay: 'Blood pressure',
        value: '130/82',
        unit: 'mmHg',
        effectiveTime: '2026-12-10T09:32:00Z',
      },
      {
        id: 'o5',
        fhirId: 'obs-cr-1',
        category: 'laboratory',
        code: '2160-0',
        codeDisplay: 'Serum Creatinine',
        value: '1.55',
        unit: 'mg/dL',
        effectiveTime: '2025-05-12T09:05:00Z',
      },
      {
        id: 'o6',
        fhirId: 'obs-cr-2',
        category: 'laboratory',
        code: '2160-0',
        codeDisplay: 'Serum Creatinine',
        value: '1.82',
        unit: 'mg/dL',
        effectiveTime: '2026-11-12T09:05:00Z',
      },
      {
        id: 'o7',
        fhirId: 'obs-single',
        category: 'vital-signs',
        code: '8867-4',
        codeDisplay: 'Pulse',
        value: '76',
        unit: '/min',
        effectiveTime: '2026-12-10T09:32:00Z',
      },
    ];

    const { container } = render(<ObservationTrendCharts observations={observations} />);

    expect(screen.getByTestId('vitals-trend-section')).toBeInTheDocument();
    expect(screen.getByTestId('trend-chart-4548-4')).toHaveTextContent('Latest: 7.2 %');
    expect(screen.getByTestId('trend-chart-85354-9')).toHaveTextContent('Latest: 130/82 mmHg');
    expect(screen.getByTestId('trend-chart-2160-0')).toHaveTextContent('Latest: 1.82 mg/dL');

    // Single-reading measure should not produce a trend chart
    expect(screen.queryByTestId('trend-chart-8867-4')).not.toBeInTheDocument();

    // Renders inline SVGs (zero charting dependencies)
    const svgs = container.querySelectorAll('svg');
    expect(svgs.length).toBe(3);

    // Blood pressure renders both Systolic and Diastolic polylines
    const bpChart = screen.getByTestId('trend-chart-85354-9');
    expect(bpChart.querySelectorAll('polyline').length).toBe(2);

    // Never displays normal/abnormal/high/low/elevated classification labels
    const fullText = container.textContent || '';
    expect(fullText).not.toMatch(/\b(normal|abnormal|elevated|high|low)\b/i);
  });

  it('returns null when no repeated numeric observations exist', () => {
    const singleObs: Observation[] = [
      {
        id: 'o1',
        fhirId: 'obs-1',
        category: 'vital-signs',
        code: '8867-4',
        codeDisplay: 'Pulse',
        value: '72',
        unit: '/min',
        effectiveTime: '2026-09-20T11:02:00Z',
      },
    ];

    const { container } = render(<ObservationTrendCharts observations={singleObs} />);
    expect(container.textContent).toBe('');
  });
});
