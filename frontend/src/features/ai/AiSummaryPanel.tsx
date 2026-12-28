import React, { useEffect, useRef, useState } from 'react';
import {
  Box,
  Button,
  TextField,
  Typography,
  CircularProgress,
  Alert,
  Paper,
  Chip,
  Divider,
  Tooltip,
} from '@mui/material';
import {
  Bot,
  ClipboardList,
  ThumbsUp,
  ThumbsDown,
  AlertTriangle,
  RefreshCw,
  Clock,
  Send,
  Info,
} from 'lucide-react';
import api from '../../api/axios';
import type {
  AiSummaryResponse,
  AiSummaryRequest,
  AiSourceReference,
  AiSummaryStatusResponse,
  AiSummaryStatement,
} from '../../types';

interface AiSummaryPanelProps {
  patientId: string;
}

const DEFAULT_DISCLAIMER = 'AI-generated summary. Verify against the source records.';
const CODE_ROUTED_NOTE =
  'Looked up directly from the records. Verify against the source records.';
const QUESTION_SCOPE_NOTE =
  'Answers use the most recent records plus all readings of any test named in the question.';
const LABEL_CODE_ROUTED = 'Looked up from the records';
const LABEL_WRITTEN_BY_AI = 'Written by the AI (check the sources)';
const POLL_INTERVAL_MS = 3000;

function isCodeRoutedAnswer(generatedBy?: string): boolean {
  if (!generatedBy) return false;
  const lower = generatedBy.toLowerCase();
  return lower.includes('code-routed') || lower.startsWith('records lookup');
}

export const EXAMPLE_QUESTIONS = [
  'What is the latest HbA1c and earlier values?',
  'Does the patient have any drug allergies?',
  'Which medicines is the patient on?',
  'When was the last visit?',
] as const;

function isSystemCountSource(source: AiSourceReference): boolean {
  return (
    source.resourceType?.toLowerCase() === 'system' &&
    source.resourceId?.toUpperCase() === 'RECORD COUNTS'
  );
}

function formatSourceLabel(source: AiSourceReference): string {
  if (isSystemCountSource(source)) {
    return 'System count';
  }
  const base = `${source.resourceType}/${source.resourceId}`;
  return source.date ? `${base} (${source.date})` : base;
}

function formatElapsed(seconds: number): string {
  const safe = Math.max(0, Math.floor(seconds));
  const mins = Math.floor(safe / 60);
  const secs = safe % 60;
  if (mins === 0) {
    return `${secs}s`;
  }
  return `${mins}m ${String(secs).padStart(2, '0')}s`;
}

function isLatestResultStatement(stmt: { sources?: AiSourceReference[] }): boolean {
  return Boolean(
    stmt.sources &&
      stmt.sources.length > 0 &&
      stmt.sources.every((s) => s.resourceType?.toLowerCase() === 'observation')
  );
}

function renderSourceChips(sources: AiSourceReference[] | undefined) {
  if (!sources || sources.length === 0) return null;
  return (
    <Box sx={{ display: 'flex', flexWrap: 'wrap', gap: 0.75, mt: 0.5 }}>
      {sources.map((src, sIdx) => {
        const isSystemCount = isSystemCountSource(src);
        return (
          <Chip
            key={sIdx}
            label={isSystemCount ? 'System count' : formatSourceLabel(src)}
            size="small"
            color={isSystemCount ? 'info' : 'primary'}
            variant="outlined"
            sx={
              isSystemCount
                ? { bgcolor: 'white', fontSize: '0.72rem', fontWeight: 500 }
                : { bgcolor: 'white', fontFamily: 'monospace', fontSize: '0.72rem' }
            }
          />
        );
      })}
    </Box>
  );
}

function renderAnswerStatements(statements: AiSummaryStatement[], fallbackSummary: string) {
  if (statements.length === 0) {
    const safeFallback = /^(?:yes|no)[.!?]*$/i.test((fallbackSummary || '').trim())
      ? 'Not in the record'
      : fallbackSummary;
    return (
      <Typography variant="body1" sx={{ whiteSpace: 'pre-wrap', mb: 2, lineHeight: 1.6 }}>
        {safeFallback}
      </Typography>
    );
  }

  return (
    <Box component="ul" sx={{ pl: 2.5, mt: 0, mb: 2 }}>
      {statements.map((stmt, idx) => {
        const isBareYesNo =
          (!stmt.sources || stmt.sources.length === 0) &&
          /^(?:yes|no)[.!?]*$/i.test(stmt.text.trim());
        const displayText = isBareYesNo ? 'Not in the record' : stmt.text;
        const isNotInRecord = displayText === 'Not in the record';
        const isUnverified = !isNotInRecord && stmt.verified === false;
        const warningNote = isNotInRecord ? undefined : stmt.note;

        return (
          <Box
            component="li"
            key={`ans-${idx}`}
            sx={{
              mb: 1.5,
              '&:last-child': { mb: 0 },
              ...(isUnverified
                ? {
                    bgcolor: 'grey.100',
                    borderLeft: '3px solid',
                    borderColor: 'warning.main',
                    borderRadius: 1,
                    px: 1.5,
                    py: 1,
                  }
                : {}),
            }}
          >
            <Box sx={{ display: 'flex', alignItems: 'center', flexWrap: 'wrap', gap: 1 }}>
              <Typography
                variant="body1"
                sx={{
                  lineHeight: 1.6,
                  fontStyle: isNotInRecord || isUnverified ? 'italic' : 'normal',
                  color: isNotInRecord || isUnverified ? 'text.secondary' : 'text.primary',
                }}
              >
                {displayText}
              </Typography>
              {isUnverified && (
                <Tooltip title="No matching source record. Check manually.">
                  <Chip
                    label="Unverified"
                    size="small"
                    color="warning"
                    variant="outlined"
                    aria-label="Unverified: No matching source record. Check manually."
                    sx={{ fontSize: '0.72rem', fontWeight: 600 }}
                  />
                </Tooltip>
              )}
            </Box>
            {warningNote && (
              <Typography
                variant="caption"
                data-testid="statement-warning-note"
                sx={{ display: 'block', mt: 0.5, color: 'warning.dark', fontWeight: 500 }}
              >
                {warningNote}
              </Typography>
            )}
            {renderSourceChips(stmt.sources)}
          </Box>
        );
      })}
    </Box>
  );
}

const AiSummaryPanel: React.FC<AiSummaryPanelProps> = ({ patientId }) => {
  // Patient snapshot (code-generated by default)
  const [snapshotData, setSnapshotData] = useState<AiSummaryResponse | null>(null);
  const [snapshotLoading, setSnapshotLoading] = useState(false);
  const [snapshotPending, setSnapshotPending] = useState(false);
  const [snapshotStartedAtMs, setSnapshotStartedAtMs] = useState<number | null>(null);
  const [snapshotElapsedSeconds, setSnapshotElapsedSeconds] = useState(0);
  const [snapshotError, setSnapshotError] = useState<string | null>(null);

  // Ask the AI about this patient
  const [question, setQuestion] = useState('');
  const [submittedQuestion, setSubmittedQuestion] = useState<string | null>(null);
  const [answerData, setAnswerData] = useState<AiSummaryResponse | null>(null);
  const [answerStarting, setAnswerStarting] = useState(false);
  const [answerPending, setAnswerPending] = useState(false);
  const [answerStartedAtMs, setAnswerStartedAtMs] = useState<number | null>(null);
  const [answerElapsedSeconds, setAnswerElapsedSeconds] = useState(0);
  const [answerError, setAnswerError] = useState<string | null>(null);

  // Clinician accuracy feedback (scoped to answer or legacy AI overview)
  const [feedbackSubmitting, setFeedbackSubmitting] = useState(false);
  const [feedbackStatus, setFeedbackStatus] = useState<'accurate' | 'inaccurate' | null>(null);
  const [feedbackError, setFeedbackError] = useState<string | null>(null);

  const mountedRef = useRef(true);

  useEffect(() => {
    mountedRef.current = true;
    return () => {
      mountedRef.current = false;
    };
  }, []);

  const applySnapshotStatus = (data: AiSummaryStatusResponse) => {
    if (!mountedRef.current) return;

    if (data.status === 'ready' && data.summary) {
      setSnapshotData({
        ...data.summary,
        cached: Boolean(data.cached || data.summary.cached),
      });
      setSnapshotPending(false);
      setSnapshotStartedAtMs(null);
      setSnapshotError(null);
    } else if (data.status === 'pending') {
      const parsedStart = data.startedAt ? Date.parse(data.startedAt) : Number.NaN;
      const startMs = Number.isNaN(parsedStart) ? Date.now() : parsedStart;
      setSnapshotPending(true);
      setSnapshotStartedAtMs((prev) => prev ?? startMs);
      setSnapshotElapsedSeconds(Math.max(0, Math.floor((Date.now() - startMs) / 1000)));
      setSnapshotError(null);
    } else if (data.status === 'failed') {
      setSnapshotPending(false);
      setSnapshotStartedAtMs(null);
      setSnapshotError(data.error || 'Unable to load patient snapshot. Please try again.');
    } else {
      setSnapshotPending(false);
      setSnapshotStartedAtMs(null);
    }
  };

  const applyAnswerStatus = (data: AiSummaryStatusResponse) => {
    if (!mountedRef.current) return;

    if (data.status === 'ready' && data.summary) {
      setAnswerData({
        ...data.summary,
        cached: Boolean(data.cached || data.summary.cached),
      });
      setAnswerPending(false);
      setAnswerStartedAtMs(null);
      setAnswerError(null);
    } else if (data.status === 'pending') {
      const parsedStart = data.startedAt ? Date.parse(data.startedAt) : Number.NaN;
      const startMs = Number.isNaN(parsedStart) ? Date.now() : parsedStart;
      setAnswerPending(true);
      setAnswerStartedAtMs((prev) => prev ?? startMs);
      setAnswerElapsedSeconds(Math.max(0, Math.floor((Date.now() - startMs) / 1000)));
      setAnswerError(null);
    } else if (data.status === 'failed') {
      setAnswerPending(false);
      setAnswerStartedAtMs(null);
      setAnswerError(data.error || 'AI question answering failed. Please try again.');
    } else {
      setAnswerPending(false);
      setAnswerStartedAtMs(null);
    }
  };

  const formatApiError = (err: any, fallback: string): string => {
    if (err?.response?.status === 503) {
      return 'AI service is currently unavailable.';
    }
    if (err?.response?.status === 403 && err?.response?.data?.code === 'CONSENT_REQUIRED') {
      return (
        err?.response?.data?.message ||
        'Patient consent must be recorded before generating an AI summary.'
      );
    }
    return err?.response?.data?.message || fallback;
  };

  // Load Patient snapshot immediately on mount / patient change
  useEffect(() => {
    let cancelled = false;
    setSnapshotData(null);
    setSnapshotPending(false);
    setSnapshotStartedAtMs(null);
    setSnapshotElapsedSeconds(0);
    setSnapshotError(null);

    setQuestion('');
    setSubmittedQuestion(null);
    setAnswerData(null);
    setAnswerStarting(false);
    setAnswerPending(false);
    setAnswerStartedAtMs(null);
    setAnswerElapsedSeconds(0);
    setAnswerError(null);
    setFeedbackStatus(null);
    setFeedbackError(null);

    const loadSnapshot = async () => {
      setSnapshotLoading(true);
      try {
        const res = await api.get<AiSummaryStatusResponse>(
          `/api/patients/${patientId}/ai/summary/status`
        );
        if (cancelled) return;
        if (res?.data && res.data.status !== 'idle') {
          applySnapshotStatus(res.data);
          return;
        }
        // Snapshot not cached yet -> request code-generated snapshot immediately
        const startRes = await api.post<AiSummaryStatusResponse>(
          `/api/patients/${patientId}/ai/summary/start`,
          {}
        );
        if (!cancelled && startRes?.data) {
          applySnapshotStatus(startRes.data);
        }
      } catch (err: any) {
        if (!cancelled && mountedRef.current) {
          setSnapshotError(formatApiError(err, 'Unable to load patient snapshot.'));
        }
      } finally {
        if (!cancelled && mountedRef.current) {
          setSnapshotLoading(false);
        }
      }
    };

    loadSnapshot();
    return () => {
      cancelled = true;
    };
  }, [patientId]);

  // Poll snapshot status if backend is running with legacy ai.default-overview.enabled=true
  useEffect(() => {
    if (!snapshotPending) return;

    const poll = async () => {
      try {
        const res = await api.get<AiSummaryStatusResponse>(
          `/api/patients/${patientId}/ai/summary/status`
        );
        if (res?.data) {
          applySnapshotStatus(res.data);
        }
      } catch (err: any) {
        if (!mountedRef.current) return;
        setSnapshotPending(false);
        setSnapshotStartedAtMs(null);
        setSnapshotError(formatApiError(err, 'Failed to check patient snapshot status.'));
      }
    };

    const intervalId = window.setInterval(poll, POLL_INTERVAL_MS);
    return () => window.clearInterval(intervalId);
  }, [snapshotPending, patientId]);

  useEffect(() => {
    if (!snapshotPending || snapshotStartedAtMs === null) return;
    const tick = () => {
      setSnapshotElapsedSeconds(Math.max(0, Math.floor((Date.now() - snapshotStartedAtMs) / 1000)));
    };
    tick();
    const timerId = window.setInterval(tick, 1000);
    return () => window.clearInterval(timerId);
  }, [snapshotPending, snapshotStartedAtMs]);

  // Poll question status every 3 seconds while an LLM question job is pending
  useEffect(() => {
    if (!answerPending || !submittedQuestion) return;

    const poll = async () => {
      try {
        const res = await api.get<AiSummaryStatusResponse>(
          `/api/patients/${patientId}/ai/summary/status?question=${encodeURIComponent(submittedQuestion)}`
        );
        if (res?.data) {
          applyAnswerStatus(res.data);
        }
      } catch (err: any) {
        if (!mountedRef.current) return;
        setAnswerPending(false);
        setAnswerStartedAtMs(null);
        setAnswerError(formatApiError(err, 'Failed to check question status.'));
      }
    };

    const intervalId = window.setInterval(poll, POLL_INTERVAL_MS);
    return () => window.clearInterval(intervalId);
  }, [answerPending, patientId, submittedQuestion]);

  useEffect(() => {
    if (!answerPending || answerStartedAtMs === null) return;
    const tick = () => {
      setAnswerElapsedSeconds(Math.max(0, Math.floor((Date.now() - answerStartedAtMs) / 1000)));
    };
    tick();
    const timerId = window.setInterval(tick, 1000);
    return () => window.clearInterval(timerId);
  }, [answerPending, answerStartedAtMs]);

  const handleRefreshSnapshot = async () => {
    setSnapshotLoading(true);
    setSnapshotError(null);
    try {
      const requestPayload: AiSummaryRequest = { regenerate: true };
      const response = await api.post<AiSummaryStatusResponse>(
        `/api/patients/${patientId}/ai/summary/start`,
        requestPayload
      );
      if (response?.data) {
        applySnapshotStatus(response.data);
      }
    } catch (err: any) {
      if (mountedRef.current) {
        setSnapshotError(formatApiError(err, 'Unable to refresh patient snapshot.'));
      }
    } finally {
      if (mountedRef.current) {
        setSnapshotLoading(false);
      }
    }
  };

  const handleAskQuestion = async (overrideQuestion?: string) => {
    const raw = overrideQuestion !== undefined ? overrideQuestion : question;
    const trimmed = raw.trim();
    if (!trimmed) return;

    if (overrideQuestion !== undefined) {
      setQuestion(trimmed);
    }

    setSubmittedQuestion(trimmed);
    setAnswerStarting(true);
    setAnswerError(null);
    setAnswerData(null);
    setFeedbackStatus(null);
    setFeedbackError(null);

    try {
      const requestPayload: AiSummaryRequest = { question: trimmed };
      const response = await api.post<AiSummaryStatusResponse>(
        `/api/patients/${patientId}/ai/summary/start`,
        requestPayload
      );
      if (response?.data) {
        if (response.data.status === 'pending') {
          const parsedStart = response.data.startedAt ? Date.parse(response.data.startedAt) : Number.NaN;
          const startMs = Number.isNaN(parsedStart) ? Date.now() : parsedStart;
          setAnswerStartedAtMs(startMs);
          setAnswerElapsedSeconds(Math.max(0, Math.floor((Date.now() - startMs) / 1000)));
        }
        applyAnswerStatus(response.data);
      }
    } catch (err: any) {
      if (mountedRef.current) {
        setAnswerError(
          formatApiError(err, 'An unexpected error occurred while answering your question.')
        );
      }
    } finally {
      if (mountedRef.current) {
        setAnswerStarting(false);
      }
    }
  };

  const handleFeedback = async (auditLogId: string | undefined, accurate: boolean) => {
    if (!auditLogId) {
      setFeedbackError('Cannot submit feedback without a summary audit reference.');
      return;
    }
    setFeedbackSubmitting(true);
    setFeedbackError(null);
    try {
      await api.post(`/api/patients/${patientId}/ai/summary/feedback`, {
        auditLogId,
        accurate,
      });
      setFeedbackStatus(accurate ? 'accurate' : 'inaccurate');
    } catch (err: any) {
      setFeedbackError(err.response?.data?.message || 'Failed to save feedback. Please try again.');
    } finally {
      setFeedbackSubmitting(false);
    }
  };

  const snapshotBusy = snapshotLoading || snapshotPending;
  const answerBusy = answerStarting || answerPending;

  const snapshotStatements = snapshotData?.statements ?? [];
  const recordStatements = snapshotStatements.filter((stmt) => stmt.origin === 'records');
  const generalRecordStatements = recordStatements.filter((stmt) => !isLatestResultStatement(stmt));
  const latestResultStatements = recordStatements.filter(isLatestResultStatement);
  const legacyOverviewStatements = snapshotStatements.filter((stmt) => stmt.origin !== 'records');

  const answerStatements = (answerData?.statements ?? []).filter(
    (stmt) => stmt.origin !== 'records'
  );

  return (
    <Box sx={{ mt: 1, display: 'flex', flexDirection: 'column', gap: 2.5 }}>
      {/* Block 1: Code-generated Patient snapshot (instant, no LLM required) */}
      <Paper
        elevation={0}
        data-testid="patient-snapshot-section"
        sx={{
          p: 3,
          border: '1px solid',
          borderColor: 'grey.300',
          borderLeft: '4px solid',
          borderLeftColor: 'primary.main',
          borderRadius: 2,
          bgcolor: 'background.paper',
        }}
      >
        <Box
          sx={{
            display: 'flex',
            justifyContent: 'space-between',
            alignItems: 'center',
            flexWrap: 'wrap',
            gap: 1,
            mb: 0.5,
          }}
        >
          <Typography
            variant="subtitle1"
            sx={{ display: 'flex', alignItems: 'center', fontWeight: 600 }}
          >
            <ClipboardList size={18} style={{ marginRight: 8, color: '#005ea2' }} />
            Patient snapshot
          </Typography>
          <Box sx={{ display: 'flex', alignItems: 'center', gap: 1 }}>
            {snapshotData?.cached && (
              <Chip
                label="From cache"
                size="small"
                color="default"
                variant="outlined"
                sx={{ height: 22, fontSize: '0.72rem' }}
              />
            )}
            <Button
              size="small"
              variant="outlined"
              startIcon={snapshotBusy ? <CircularProgress size={14} /> : <RefreshCw size={14} />}
              onClick={handleRefreshSnapshot}
              disabled={snapshotBusy}
            >
              Refresh
            </Button>
          </Box>
        </Box>

        <Typography variant="caption" color="text.secondary" sx={{ display: 'block', mb: 2 }}>
          Direct clinical facts extracted from synced patient records.
        </Typography>

        {snapshotLoading && !snapshotData && !snapshotPending && (
          <Box sx={{ display: 'flex', alignItems: 'center', gap: 1.5, py: 2 }}>
            <CircularProgress size={18} />
            <Typography variant="body2" color="text.secondary">
              Loading patient snapshot...
            </Typography>
          </Box>
        )}

        {snapshotPending && (
          <Alert severity="info" icon={<CircularProgress size={18} />} sx={{ mb: 2 }}>
            <Box sx={{ display: 'flex', alignItems: 'center', gap: 1.5, flexWrap: 'wrap' }}>
              <Typography variant="body2" sx={{ fontWeight: 600 }}>
                Generating snapshot...
              </Typography>
              <Chip
                icon={<Clock size={14} />}
                label={`Elapsed: ${formatElapsed(snapshotElapsedSeconds)}`}
                size="small"
                variant="outlined"
                color="info"
              />
            </Box>
          </Alert>
        )}

        {snapshotError && (
          <Alert severity="warning" sx={{ mb: 2 }}>
            {snapshotError}
          </Alert>
        )}

        {recordStatements.length > 0 && (
          <>
            {generalRecordStatements.length > 0 && (
              <Box component="ul" sx={{ pl: 2.5, my: 0 }}>
                {generalRecordStatements.map((stmt, idx) => (
                  <Box
                    component="li"
                    key={`rec-${idx}`}
                    sx={{ mb: 1.5, '&:last-child': { mb: 0 } }}
                  >
                    <Typography
                      variant="body1"
                      sx={{
                        lineHeight: 1.6,
                        color: 'text.primary',
                        fontWeight: idx === 0 ? 600 : 400,
                      }}
                    >
                      {stmt.text}
                    </Typography>
                    {renderSourceChips(stmt.sources)}
                  </Box>
                ))}
              </Box>
            )}

            {latestResultStatements.length > 0 && (
              <Box
                data-testid="latest-results-group"
                sx={{
                  mt: generalRecordStatements.length > 0 ? 2 : 0,
                  pt: generalRecordStatements.length > 0 ? 2 : 0,
                  borderTop: generalRecordStatements.length > 0 ? '1px solid' : 'none',
                  borderColor: 'grey.200',
                }}
              >
                <Typography
                  variant="subtitle2"
                  sx={{ fontWeight: 600, mb: 1, color: 'text.primary' }}
                >
                  Latest results
                </Typography>
                <Box component="ul" sx={{ pl: 2.5, my: 0 }}>
                  {latestResultStatements.map((stmt, idx) => (
                    <Box
                      component="li"
                      key={`res-${idx}`}
                      sx={{ mb: 1.25, '&:last-child': { mb: 0 } }}
                    >
                      <Typography variant="body2" sx={{ lineHeight: 1.6, color: 'text.primary' }}>
                        {stmt.text}
                      </Typography>
                      {renderSourceChips(stmt.sources)}
                    </Box>
                  ))}
                </Box>
              </Box>
            )}

            {snapshotData?.generatedAt && (
              <Typography
                variant="caption"
                color="text.secondary"
                sx={{ display: 'block', mt: 2 }}
              >
                Generated at {new Date(snapshotData.generatedAt).toLocaleString()}
              </Typography>
            )}
          </>
        )}

        {/* Legacy optional AI overview if backend explicitly sets ai.default-overview.enabled=true */}
        {legacyOverviewStatements.length > 0 && (
          <Box sx={{ mt: 2.5, pt: 2, borderTop: '1px solid', borderColor: 'grey.200' }}>
            <Alert severity="warning" icon={<AlertTriangle size={18} />} sx={{ mb: 2 }}>
              <strong>{snapshotData?.disclaimer || DEFAULT_DISCLAIMER}</strong>
            </Alert>
            {renderAnswerStatements(legacyOverviewStatements, snapshotData?.summary || '')}
          </Box>
        )}
      </Paper>

      {/* Block 2: Ask the AI about this patient */}
      <Paper
        elevation={0}
        data-testid="ask-ai-section"
        sx={{
          p: 3,
          border: '1px solid',
          borderColor: 'grey.300',
          borderRadius: 2,
          bgcolor: '#f8fafc',
        }}
      >
        <Typography
          variant="subtitle1"
          sx={{ display: 'flex', alignItems: 'center', fontWeight: 600, mb: 1 }}
        >
          <Bot size={18} style={{ marginRight: 8, color: '#005ea2' }} />
          Ask the AI about this patient
        </Typography>

        <Typography variant="body2" color="text.secondary" sx={{ mb: 1.5 }}>
          Select an example question or ask your own question about this patient&apos;s chart:
        </Typography>

        {/* 4 clickable example questions */}
        <Box
          data-testid="example-questions"
          sx={{ display: 'flex', flexWrap: 'wrap', gap: 1, mb: 2 }}
        >
          {EXAMPLE_QUESTIONS.map((exampleQ) => (
            <Chip
              key={exampleQ}
              label={exampleQ}
              onClick={() => handleAskQuestion(exampleQ)}
              disabled={answerBusy}
              clickable
              variant="outlined"
              color="primary"
              sx={{
                bgcolor: 'white',
                height: 'auto',
                py: 0.5,
                '& .MuiChip-label': { whiteSpace: 'normal' },
              }}
            />
          ))}
        </Box>

        <Box
          component="form"
          onSubmit={(e: React.FormEvent) => {
            e.preventDefault();
            handleAskQuestion();
          }}
          sx={{ display: 'flex', gap: 1.5, flexWrap: 'wrap', mb: answerPending || answerError || answerData ? 2.5 : 0 }}
        >
          <TextField
            id="ai-summary-question"
            label="Ask a question about this patient"
            sx={{ flexGrow: 1, minWidth: { xs: '100%', sm: 260 }, bgcolor: 'white' }}
            size="small"
            placeholder="e.g. What is the latest HbA1c and earlier values?"
            value={question}
            onChange={(e) => setQuestion(e.target.value)}
            disabled={answerBusy}
          />
          <Button
            type="submit"
            variant="contained"
            startIcon={answerStarting ? <CircularProgress size={16} color="inherit" /> : <Send size={15} />}
            disabled={answerBusy || !question.trim()}
            sx={{ minWidth: 120 }}
          >
            {answerStarting ? 'Asking...' : 'Ask AI'}
          </Button>
        </Box>

        {answerPending && (
          <Alert severity="info" icon={<CircularProgress size={18} />} sx={{ mb: 2 }}>
            <Box sx={{ display: 'flex', flexDirection: 'column', gap: 0.5 }}>
              <Box sx={{ display: 'flex', alignItems: 'center', gap: 1.5, flexWrap: 'wrap' }}>
                <Typography variant="body2" sx={{ fontWeight: 600 }}>
                  Answering question (can take a few minutes on this computer)...
                </Typography>
                <Chip
                  icon={<Clock size={14} />}
                  label={`Elapsed: ${formatElapsed(answerElapsedSeconds)}`}
                  size="small"
                  variant="outlined"
                  color="info"
                />
              </Box>
              <Typography variant="caption" color="text.secondary">
                You can review the patient snapshot above while the answer is being prepared.
              </Typography>
            </Box>
          </Alert>
        )}

        {answerError && (
          <Alert severity="warning" sx={{ mb: 2 }}>
            {answerError}
          </Alert>
        )}

        {answerData &&
          (() => {
            const codeRouted = isCodeRoutedAnswer(answerData.generatedBy);
            return (
              <Box data-testid="ai-answer-section">
                {!codeRouted && (
                  <Alert
                    severity="warning"
                    icon={<AlertTriangle size={18} />}
                    data-testid="ai-generated-banner"
                    sx={{ mb: 2 }}
                  >
                    <strong>{answerData.disclaimer || DEFAULT_DISCLAIMER}</strong> Summarizes existing
                    records only — does not diagnose or suggest treatment.
                  </Alert>
                )}

                <Box
                  sx={{
                    display: 'flex',
                    alignItems: 'center',
                    justifyContent: 'space-between',
                    flexWrap: 'wrap',
                    gap: 1,
                    mb: codeRouted ? 0.75 : 1.5,
                  }}
                >
                  {submittedQuestion ? (
                    <Typography variant="subtitle2" sx={{ fontWeight: 600, color: 'text.primary' }}>
                      Question: {submittedQuestion}
                    </Typography>
                  ) : (
                    <span />
                  )}
                  <Chip
                    data-testid="answer-origin-label"
                    icon={codeRouted ? <ClipboardList size={14} /> : <Bot size={14} />}
                    label={codeRouted ? LABEL_CODE_ROUTED : LABEL_WRITTEN_BY_AI}
                    size="small"
                    color={codeRouted ? 'success' : 'warning'}
                    variant="outlined"
                    sx={{ bgcolor: 'white', fontWeight: 600, fontSize: '0.75rem' }}
                  />
                </Box>

                {codeRouted && (
                  <Typography
                    variant="caption"
                    color="text.secondary"
                    data-testid="code-routed-note"
                    sx={{ display: 'block', mb: 1.5 }}
                  >
                    {CODE_ROUTED_NOTE}
                  </Typography>
                )}

                {renderAnswerStatements(answerStatements, answerData.summary)}

                <Box
                  data-testid="question-scope-note"
                  sx={{
                    display: 'flex',
                    alignItems: 'center',
                    gap: 0.75,
                    mt: 1.5,
                    p: 1.25,
                    borderRadius: 1,
                    bgcolor: 'white',
                    border: '1px solid',
                    borderColor: 'grey.200',
                  }}
                >
                  <Info size={14} style={{ color: '#005ea2', flexShrink: 0 }} />
                  <Typography variant="caption" color="text.secondary">
                    {QUESTION_SCOPE_NOTE}
                  </Typography>
                </Box>

                <Divider sx={{ my: 2 }} />

                <Box
                  sx={{
                    display: 'flex',
                    alignItems: 'center',
                    justifyContent: 'space-between',
                    flexWrap: 'wrap',
                    gap: 1.5,
                  }}
                >
                  <Typography variant="body2" color="text.secondary" sx={{ fontWeight: 500 }}>
                    Clinician verification:
                  </Typography>
                  <Box sx={{ display: 'flex', gap: 1 }}>
                    <Button
                      size="small"
                      variant={feedbackStatus === 'accurate' ? 'contained' : 'outlined'}
                      color="success"
                      startIcon={<ThumbsUp size={15} />}
                      onClick={() => handleFeedback(answerData.auditLogId, true)}
                      disabled={feedbackSubmitting || !answerData.auditLogId}
                    >
                      Mark Accurate
                    </Button>
                    <Button
                      size="small"
                      variant={feedbackStatus === 'inaccurate' ? 'contained' : 'outlined'}
                      color="error"
                      startIcon={<ThumbsDown size={15} />}
                      onClick={() => handleFeedback(answerData.auditLogId, false)}
                      disabled={feedbackSubmitting || !answerData.auditLogId}
                    >
                      Mark Inaccurate
                    </Button>
                  </Box>
                </Box>

                {feedbackStatus && (
                  <Alert
                    severity={feedbackStatus === 'accurate' ? 'success' : 'info'}
                    sx={{ mt: 1.5 }}
                  >
                    Feedback saved: marked as {feedbackStatus}.
                  </Alert>
                )}
                {feedbackError && (
                  <Alert severity="error" sx={{ mt: 1.5 }}>
                    {feedbackError}
                  </Alert>
                )}

                <Box
                  sx={{
                    mt: 2,
                    display: 'flex',
                    justifyContent: 'space-between',
                    alignItems: 'center',
                    flexWrap: 'wrap',
                    gap: 1,
                    color: 'text.secondary',
                    fontSize: '0.75rem',
                  }}
                >
                  <Box sx={{ display: 'flex', alignItems: 'center', gap: 1 }}>
                    <Typography variant="caption">Source: {answerData.generatedBy}</Typography>
                    {answerData.cached && (
                      <Chip
                        label="From cache"
                        size="small"
                        color="default"
                        variant="outlined"
                        sx={{ height: 20, fontSize: '0.7rem' }}
                      />
                    )}
                  </Box>
                  <Typography variant="caption">
                    {answerData.generatedAt
                      ? `Generated at ${new Date(answerData.generatedAt).toLocaleString()}`
                      : ''}
                  </Typography>
                </Box>
              </Box>
            );
          })()}
      </Paper>
    </Box>
  );
};

export default AiSummaryPanel;
