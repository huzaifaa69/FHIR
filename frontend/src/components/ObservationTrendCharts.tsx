import React, { useMemo } from 'react';
import { Box, Grid, Paper, Typography, Chip } from '@mui/material';
import type { Observation } from '../types';
import { formatShortDate } from '../utils/clinicalFormat';

interface ObservationTrendChartsProps {
  observations: Observation[];
}

interface TrendPoint {
  id: string;
  dateIso: string;
  timestamp: number;
  rawValue: string;
  unit: string;
  primary: number;
  secondary?: number; // diastolic for blood pressure
}

interface MeasureSeries {
  key: string;
  label: string;
  unit: string;
  isBloodPressure: boolean;
  priority: number;
  points: TrendPoint[];
}

const BP_REGEX = /^\s*(\d+(?:\.\d+)?)\s*\/\s*(\d+(?:\.\d+)?)\s*$/;
const NUM_REGEX = /^\s*(-?\d+(?:\.\d+)?)\s*$/;

function getMeasurePriority(code?: string, display?: string): number {
  const c = (code || '').trim();
  const d = (display || '').toLowerCase();

  if (c === '4548-4' || d.includes('hba1c') || d.includes('a1c')) return 1;
  if (c === '85354-9' || d.includes('blood pressure')) return 2;
  if (c === '1558-6' || c === '1521-4' || d.includes('glucose') || d.includes('fbs') || d.includes('ppbs')) return 3;
  if (c === '3016-3' || d.includes('tsh') || d.includes('thyroid stimulating')) return 4;
  if (c === '2160-0' || d.includes('creatinine')) return 5;
  return 10;
}

export function buildRepeatedMeasureSeries(observations: Observation[]): MeasureSeries[] {
  const groups = new Map<string, MeasureSeries>();

  for (const obs of observations) {
    if (!obs.value) continue;
    const rawValue = obs.value;
    const unit = obs.unit || '';

    const bpMatch = BP_REGEX.exec(rawValue);
    const numMatch = bpMatch ? null : NUM_REGEX.exec(rawValue);
    if (!bpMatch && !numMatch) {
      continue;
    }

    const primary = bpMatch ? Number(bpMatch[1]) : Number(numMatch![1]);
    const secondary = bpMatch ? Number(bpMatch[2]) : undefined;
    if (Number.isNaN(primary) || (secondary !== undefined && Number.isNaN(secondary))) {
      continue;
    }

    const parsedTime = obs.effectiveTime ? Date.parse(obs.effectiveTime) : Number.NaN;
    const timestamp = Number.isNaN(parsedTime) ? 0 : parsedTime;
    const label = obs.codeDisplay || obs.code || 'Observation';
    const key = (obs.code && obs.code.trim()) || label.toLowerCase();

    const existing = groups.get(key);
    const point: TrendPoint = {
      id: obs.id,
      dateIso: obs.effectiveTime || '',
      timestamp,
      rawValue,
      unit,
      primary,
      secondary,
    };

    if (existing) {
      existing.points.push(point);
      if (bpMatch) existing.isBloodPressure = true;
      if (!existing.unit && unit) existing.unit = unit;
    } else {
      groups.set(key, {
        key,
        label,
        unit,
        isBloodPressure: Boolean(bpMatch),
        priority: getMeasurePriority(obs.code, obs.codeDisplay),
        points: [point],
      });
    }
  }

  return Array.from(groups.values())
    .filter((series) => series.points.length >= 2)
    .map((series) => ({
      ...series,
      points: [...series.points].sort((a, b) => a.timestamp - b.timestamp),
    }))
    .sort((a, b) => {
      if (a.priority !== b.priority) return a.priority - b.priority;
      return a.label.localeCompare(b.label);
    });
}

function formatAxisTick(value: number): string {
  if (Math.abs(value) >= 100 || Number.isInteger(value)) {
    return String(Math.round(value * 10) / 10);
  }
  return value.toFixed(1);
}

const CHART_WIDTH = 420;
const CHART_HEIGHT = 170;
const PAD_LEFT = 46;
const PAD_RIGHT = 18;
const PAD_TOP = 18;
const PAD_BOTTOM = 30;
const PLOT_W = CHART_WIDTH - PAD_LEFT - PAD_RIGHT;
const PLOT_H = CHART_HEIGHT - PAD_TOP - PAD_BOTTOM;

const SingleTrendChart: React.FC<{ series: MeasureSeries }> = ({ series }) => {
  const allValues = series.points.flatMap((p) =>
    p.secondary !== undefined ? [p.primary, p.secondary] : [p.primary]
  );
  const rawMin = Math.min(...allValues);
  const rawMax = Math.max(...allValues);
  const span = rawMax - rawMin;
  const padding = span === 0 ? Math.max(Math.abs(rawMin) * 0.1, 1) : span * 0.15;
  const yMin = rawMin - padding;
  const yMax = rawMax + padding;
  const ySpan = yMax - yMin || 1;

  const xFor = (idx: number): number => {
    if (series.points.length === 1) return PAD_LEFT + PLOT_W / 2;
    return PAD_LEFT + (idx / (series.points.length - 1)) * PLOT_W;
  };

  const yFor = (val: number): number => {
    return PAD_TOP + PLOT_H - ((val - yMin) / ySpan) * PLOT_H;
  };

  const primaryPath = series.points
    .map((p, idx) => `${xFor(idx).toFixed(1)},${yFor(p.primary).toFixed(1)}`)
    .join(' ');

  const secondaryPoints = series.points.filter((p) => p.secondary !== undefined);
  const secondaryPath =
    series.isBloodPressure && secondaryPoints.length >= 2
      ? series.points
          .map((p, idx) =>
            p.secondary !== undefined
              ? `${xFor(idx).toFixed(1)},${yFor(p.secondary).toFixed(1)}`
              : null
          )
          .filter(Boolean)
          .join(' ')
      : '';

  const first = series.points[0];
  const latest = series.points[series.points.length - 1];
  const yMid = (yMin + yMax) / 2;

  const ariaSummary = `Trend chart for ${series.label}: ${series.points.length} readings from ${first.rawValue}${first.unit ? ` ${first.unit}` : ''} on ${formatShortDate(first.dateIso)} to ${latest.rawValue}${latest.unit ? ` ${latest.unit}` : ''} on ${formatShortDate(latest.dateIso)}`;

  return (
    <Paper
      elevation={0}
      data-testid={`trend-chart-${series.key}`}
      sx={{
        p: 2,
        border: '1px solid',
        borderColor: 'grey.200',
        borderRadius: 2,
        bgcolor: '#ffffff',
        height: '100%',
        display: 'flex',
        flexDirection: 'column',
      }}
    >
      <Box sx={{ display: 'flex', justifyContent: 'space-between', alignItems: 'baseline', gap: 1, mb: 1, flexWrap: 'wrap' }}>
        <Typography variant="subtitle2" sx={{ fontWeight: 700, color: 'text.primary' }}>
          {series.label}
        </Typography>
        <Typography variant="body2" sx={{ fontWeight: 600, color: 'text.primary' }}>
          Latest: {latest.rawValue}
          {latest.unit ? ` ${latest.unit}` : ''}
        </Typography>
      </Box>

      {series.isBloodPressure && (
        <Box sx={{ display: 'flex', gap: 2, mb: 0.75, fontSize: '0.72rem', color: 'text.secondary' }}>
          <Box sx={{ display: 'flex', alignItems: 'center', gap: 0.5 }}>
            <Box sx={{ width: 14, height: 2, bgcolor: '#005ea2' }} />
            <span>Systolic</span>
          </Box>
          <Box sx={{ display: 'flex', alignItems: 'center', gap: 0.5 }}>
            <Box sx={{ width: 14, height: 0, borderTop: '2px dashed #475569' }} />
            <span>Diastolic</span>
          </Box>
        </Box>
      )}

      <Box sx={{ width: '100%', overflow: 'hidden' }}>
        <svg
          role="img"
          aria-label={ariaSummary}
          viewBox={`0 0 ${CHART_WIDTH} ${CHART_HEIGHT}`}
          width="100%"
          style={{ display: 'block', maxHeight: 190 }}
        >
          <title>{ariaSummary}</title>

          {/* Horizontal grid lines & Y axis labels */}
          {[yMax, yMid, yMin].map((tick, idx) => {
            const y = yFor(tick);
            return (
              <g key={idx}>
                <line
                  x1={PAD_LEFT}
                  y1={y}
                  x2={CHART_WIDTH - PAD_RIGHT}
                  y2={y}
                  stroke="#e5e7eb"
                  strokeWidth="1"
                />
                <text
                  x={PAD_LEFT - 6}
                  y={y + 4}
                  textAnchor="end"
                  fontSize="10"
                  fill="#64748b"
                >
                  {formatAxisTick(tick)}
                </text>
              </g>
            );
          })}

          {/* Primary trend line (neutral clinical blue — never normal/abnormal colored) */}
          <polyline
            fill="none"
            stroke="#005ea2"
            strokeWidth="2.25"
            strokeLinejoin="round"
            strokeLinecap="round"
            points={primaryPath}
          />

          {/* Secondary diastolic line for blood pressure */}
          {secondaryPath && (
            <polyline
              fill="none"
              stroke="#475569"
              strokeWidth="2"
              strokeDasharray="5 3"
              strokeLinejoin="round"
              strokeLinecap="round"
              points={secondaryPath}
            />
          )}

          {/* Data points with native SVG tooltips showing exact recorded value + unit */}
          {series.points.map((pt, idx) => {
            const cx = xFor(idx);
            const cy = yFor(pt.primary);
            const exactLabel = `${formatShortDate(pt.dateIso)}: ${pt.rawValue}${pt.unit ? ` ${pt.unit}` : ''}`;
            return (
              <g key={pt.id}>
                <circle cx={cx} cy={cy} r="4" fill="#005ea2" stroke="#ffffff" strokeWidth="1.5">
                  <title>{exactLabel}</title>
                </circle>
                {pt.secondary !== undefined && (
                  <circle
                    cx={cx}
                    cy={yFor(pt.secondary)}
                    r="3.5"
                    fill="#ffffff"
                    stroke="#475569"
                    strokeWidth="2"
                  >
                    <title>{exactLabel}</title>
                  </circle>
                )}
              </g>
            );
          })}

          {/* X-axis start and end dates */}
          <text x={PAD_LEFT} y={CHART_HEIGHT - 8} textAnchor="start" fontSize="10" fill="#64748b">
            {formatShortDate(first.dateIso)}
          </text>
          <text
            x={CHART_WIDTH - PAD_RIGHT}
            y={CHART_HEIGHT - 8}
            textAnchor="end"
            fontSize="10"
            fill="#64748b"
          >
            {formatShortDate(latest.dateIso)}
          </text>
        </svg>
      </Box>

      {/* Exact recorded chronological values strip (neutral styling) */}
      <Box sx={{ display: 'flex', flexWrap: 'wrap', gap: 0.75, mt: 1, pt: 1, borderTop: '1px solid', borderColor: 'grey.100' }}>
        {series.points.slice(-6).map((pt) => (
          <Chip
            key={pt.id}
            size="small"
            variant="outlined"
            label={`${formatShortDate(pt.dateIso)}: ${pt.rawValue}${pt.unit ? ` ${pt.unit}` : ''}`}
            sx={{
              fontSize: '0.7rem',
              bgcolor: '#f8fafc',
              borderColor: 'grey.300',
              color: 'text.primary',
            }}
          />
        ))}
      </Box>
    </Paper>
  );
};

const ObservationTrendCharts: React.FC<ObservationTrendChartsProps> = ({ observations }) => {
  const repeatedSeries = useMemo(() => buildRepeatedMeasureSeries(observations), [observations]);

  if (repeatedSeries.length === 0) {
    return null;
  }

  return (
    <Box sx={{ mb: 3 }} data-testid="vitals-trend-section">
      <Typography variant="subtitle1" sx={{ fontWeight: 700, mb: 0.5 }}>
        Trends for Repeated Measures
      </Typography>
      <Typography variant="body2" color="text.secondary" sx={{ mb: 2 }}>
        Recorded values and units are shown exactly as stored without automated reference-range classification.
      </Typography>
      <Grid container spacing={2}>
        {repeatedSeries.map((series) => (
          <Grid size={{ xs: 12, md: 6 }} key={series.key}>
            <SingleTrendChart series={series} />
          </Grid>
        ))}
      </Grid>
    </Box>
  );
};

export default ObservationTrendCharts;
