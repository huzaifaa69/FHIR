import React, { useEffect, useRef, useState } from 'react';
import {
  Box, Button, TextField, Typography, CircularProgress, Alert, Paper, Chip, Divider, Tooltip
} from '@mui/material';
import { Bot, ClipboardList, FileText, ThumbsUp, ThumbsDown, AlertTriangle, RefreshCw, Clock } from 'lucide-react';
import api from '../../api/axios';
import type {
  AiSummaryResponse,
  AiSummaryRequest,
  AiSourceReference,
  AiSummaryStatusResponse,
} from '../../types';

interface AiSummaryPanelProps {
  patientId: string;
}

const DEFAULT_DISCLAIMER = 'AI-generated summary. Verify against the source records.';
const POLL_INTERVAL_MS = 3000;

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

const AiSummaryPanel: React.FC<AiSummaryPanelProps> = ({ patientId }) => {
  const [question, setQuestion] = useState('');
  const [activeQuestion, setActiveQuestion] = useState<string | undefined>(undefined);
  const [summaryData, setSummaryData] = useState<AiSummaryResponse | null>(null);
  const [starting, setStarting] = useState(false);
  const [pending, setPending] = useState(false);
  const [startedAtMs, setStartedAtMs] = useState<number | null>(null);
  const [elapsedSeconds, setElapsedSeconds] = useState(0);
  const [error, setError] = useState<string | null>(null);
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

  const applyStatusResponse = (data: AiSummaryStatusResponse) => {
    if (!mountedRef.current) return;

    if (data.status === 'ready' && data.summary) {
      const merged: AiSummaryResponse = {
        ...data.summary,
        cached: Boolean(data.cached || data.summary.cached),
      };
      setSummaryData(merged);
      setPending(false);
      setStartedAtMs(null);
      setError(null);
    } else if (data.status === 'pending') {
      const parsedStart = data.startedAt ? Date.parse(data.startedAt) : Number.NaN;
      const startMs = Number.isNaN(parsedStart) ? Date.now() : parsedStart;
      setPending(true);
      setStartedAtMs((prev) => prev ?? startMs);
      setElapsedSeconds(Math.max(0, Math.floor((Date.now() - startMs) / 1000)));
      setError(null);
    } else if (data.status === 'failed') {
      setPending(false);
      setStartedAtMs(null);
      setError(data.error || 'AI summary generation failed. Please try again.');
    } else {
      setPending(false);
      setStartedAtMs(null);
    }
  };

  // Check status on mount / patient change so returning to the page shows ready summaries immediately
  useEffect(() => {
    let cancelled = false;
    setSummaryData(null);
    setPending(false);
    setStartedAtMs(null);
    setElapsedSeconds(0);
    setError(null);
    setFeedbackStatus(null);
    setFeedbackError(null);
    setActiveQuestion(undefined);

    const checkExisting = async () => {
      try {
        const res = await api.get<AiSummaryStatusResponse>(`/api/patients/${patientId}/ai/summary/status`);
        if (!cancelled && res?.data) {
          applyStatusResponse(res.data);
        }
      } catch {
        // Ignore initial status check errors so user can still manually click Generate
      }
    };

    checkExisting();
    return () => {
      cancelled = true;
    };
  }, [patientId]);

  // Poll /status every 3 seconds while a summary job is pending
  useEffect(() => {
    if (!pending) return;

    const poll = async () => {
      try {
        const querySuffix = activeQuestion
          ? `?question=${encodeURIComponent(activeQuestion)}`
          : '';
        const res = await api.get<AiSummaryStatusResponse>(
          `/api/patients/${patientId}/ai/summary/status${querySuffix}`
        );
        if (res?.data) {
          applyStatusResponse(res.data);
        }
      } catch (err: any) {
        if (!mountedRef.current) return;
        setPending(false);
        setStartedAtMs(null);
        setError(err.response?.data?.message || 'Failed to check AI summary status.');
      }
    };

    const intervalId = window.setInterval(poll, POLL_INTERVAL_MS);
    return () => window.clearInterval(intervalId);
  }, [pending, patientId, activeQuestion]);

  // Tick elapsed-time counter every second while pending
  useEffect(() => {
    if (!pending || startedAtMs === null) return;

    const tick = () => {
      setElapsedSeconds(Math.max(0, Math.floor((Date.now() - startedAtMs) / 1000)));
    };
    tick();
    const timerId = window.setInterval(tick, 1000);
    return () => window.clearInterval(timerId);
  }, [pending, startedAtMs]);

  const handleStart = async (regenerate = false) => {
    setStarting(true);
    setError(null);
    setFeedbackStatus(null);
    setFeedbackError(null);
    if (regenerate) {
      setSummaryData(null);
    }

    const trimmedQuestion = question.trim() || undefined;
    setActiveQuestion(trimmedQuestion);

    try {
      const requestPayload: AiSummaryRequest = {
        question: trimmedQuestion,
        ...(regenerate ? { regenerate: true } : {}),
      };
      const response = await api.post<AiSummaryStatusResponse>(
        `/api/patients/${patientId}/ai/summary/start`,
        requestPayload
      );
      if (response?.data) {
        if (response.data.status === 'pending') {
          const parsedStart = response.data.startedAt ? Date.parse(response.data.startedAt) : Number.NaN;
          const startMs = Number.isNaN(parsedStart) ? Date.now() : parsedStart;
          setStartedAtMs(startMs);
          setElapsedSeconds(Math.max(0, Math.floor((Date.now() - startMs) / 1000)));
        }
        applyStatusResponse(response.data);
      }
    } catch (err: any) {
      if (err.response?.status === 503) {
        setError('AI service is currently unavailable.');
      } else if (err.response?.status === 403 && err.response?.data?.code === 'CONSENT_REQUIRED') {
        setError(
          err.response?.data?.message ||
            'Patient consent must be recorded before generating an AI summary.'
        );
      } else {
        setError(err.response?.data?.message || 'An unexpected error occurred while generating AI summary.');
      }
    } finally {
      if (mountedRef.current) {
        setStarting(false);
      }
    }
  };

  const handleFeedback = async (accurate: boolean) => {
    if (!summaryData?.auditLogId) {
      setFeedbackError('Cannot submit feedback without a summary audit reference.');
      return;
    }
    setFeedbackSubmitting(true);
    setFeedbackError(null);
    try {
      await api.post(`/api/patients/${patientId}/ai/summary/feedback`, {
        auditLogId: summaryData.auditLogId,
        accurate,
      });
      setFeedbackStatus(accurate ? 'accurate' : 'inaccurate');
    } catch (err: any) {
      setFeedbackError(err.response?.data?.message || 'Failed to save feedback. Please try again.');
    } finally {
      setFeedbackSubmitting(false);
    }
  };

  const busy = starting || pending;
  const allStatements = summaryData?.statements ?? [];
  const recordStatements = allStatements.filter((stmt) => stmt.origin === 'records');
  const isLatestResultStatement = (stmt: { sources?: AiSourceReference[] }) =>
    Boolean(
      stmt.sources &&
        stmt.sources.length > 0 &&
        stmt.sources.every((s) => s.resourceType?.toLowerCase() === 'observation')
    );
  const generalRecordStatements = recordStatements.filter((stmt) => !isLatestResultStatement(stmt));
  const latestResultStatements = recordStatements.filter(isLatestResultStatement);
  const aiStatements = allStatements.filter((stmt) => stmt.origin !== 'records');

  return (
    <Box sx={{ mt: 2 }}>
      <Typography variant="h6" sx={{ display: 'flex', alignItems: 'center', mb: 1.5, fontWeight: 600 }}>
        <Bot size={20} style={{ marginRight: 8, color: '#005ea2' }} />
        AI Patient Summary
      </Typography>

      {!summaryData && (
        <Alert
          severity="warning"
          icon={<AlertTriangle size={18} />}
          sx={{ mb: 2.5 }}
        >
          <strong>{DEFAULT_DISCLAIMER}</strong> Summarizes existing records only — does not diagnose or suggest treatment.
        </Alert>
      )}

      <Box sx={{ display: 'flex', gap: 1.5, mb: 3, flexWrap: 'wrap' }}>
        <TextField
          id="ai-summary-question"
          label="Optional clinical question"
          sx={{ flexGrow: 1, minWidth: { xs: '100%', sm: 240 } }}
          size="small"
          placeholder="Optional: Ask a specific question (e.g. 'Summarize recent observations')"
          value={question}
          onChange={(e) => setQuestion(e.target.value)}
          disabled={busy}
        />
        <Button
          variant="contained"
          onClick={() => handleStart(false)}
          disabled={busy}
          sx={{ minWidth: 160 }}
        >
          {starting ? (
            <Box sx={{ display: 'flex', alignItems: 'center', gap: 1 }}>
              <CircularProgress size={18} color="inherit" />
              <span>Starting...</span>
            </Box>
          ) : (
            'Generate Summary'
          )}
        </Button>
        {summaryData && (
          <Button
            variant="outlined"
            startIcon={<RefreshCw size={16} />}
            onClick={() => handleStart(true)}
            disabled={busy}
          >
            Regenerate
          </Button>
        )}
      </Box>

      {pending && (
        <Alert
          severity="info"
          icon={<CircularProgress size={18} />}
          sx={{ mb: 3 }}
        >
          <Box sx={{ display: 'flex', flexDirection: 'column', gap: 0.5 }}>
            <Box sx={{ display: 'flex', alignItems: 'center', gap: 1.5, flexWrap: 'wrap' }}>
              <Typography variant="body2" sx={{ fontWeight: 600 }}>
                Generating summary (can take a few minutes on this computer)...
              </Typography>
              <Chip
                icon={<Clock size={14} />}
                label={`Elapsed: ${formatElapsed(elapsedSeconds)}`}
                size="small"
                variant="outlined"
                color="info"
              />
            </Box>
            <Typography variant="caption" color="text.secondary">
              You can leave this page and come back — the ready summary will appear immediately.
            </Typography>
          </Box>
        </Alert>
      )}

      {error && (
        <Alert severity="warning" sx={{ mb: 3 }}>
          {error}
        </Alert>
      )}

      {summaryData && (
        <Box sx={{ display: 'flex', flexDirection: 'column', gap: 2.5 }}>
          {recordStatements.length > 0 && (
            <Paper
              elevation={0}
              data-testid="records-facts-section"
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
              <Typography
                variant="subtitle1"
                sx={{ display: 'flex', alignItems: 'center', fontWeight: 600, mb: 0.5 }}
              >
                <ClipboardList size={18} style={{ marginRight: 8, color: '#005ea2' }} />
                From the records
              </Typography>
              <Typography variant="caption" color="text.secondary" sx={{ display: 'block', mb: 2 }}>
                Direct clinical facts extracted from synced patient records.
              </Typography>

              {generalRecordStatements.length > 0 && (
                <Box component="ul" sx={{ pl: 2.5, my: 0 }}>
                  {generalRecordStatements.map((stmt, idx) => (
                    <Box component="li" key={`rec-${idx}`} sx={{ mb: 1.5, '&:last-child': { mb: 0 } }}>
                      <Typography variant="body1" sx={{ lineHeight: 1.6, color: 'text.primary' }}>
                        {stmt.text}
                      </Typography>
                      {stmt.sources && stmt.sources.length > 0 && (
                        <Box sx={{ display: 'flex', flexWrap: 'wrap', gap: 0.75, mt: 0.5 }}>
                          {stmt.sources.map((src, sIdx) => {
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
                      )}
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
                  <Typography variant="subtitle2" sx={{ fontWeight: 600, mb: 1, color: 'text.primary' }}>
                    Latest results
                  </Typography>
                  <Box component="ul" sx={{ pl: 2.5, my: 0 }}>
                    {latestResultStatements.map((stmt, idx) => (
                      <Box component="li" key={`res-${idx}`} sx={{ mb: 1.25, '&:last-child': { mb: 0 } }}>
                        <Typography variant="body2" sx={{ lineHeight: 1.6, color: 'text.primary' }}>
                          {stmt.text}
                        </Typography>
                        {stmt.sources && stmt.sources.length > 0 && (
                          <Box sx={{ display: 'flex', flexWrap: 'wrap', gap: 0.75, mt: 0.5 }}>
                            {stmt.sources.map((src, sIdx) => (
                              <Chip
                                key={sIdx}
                                label={formatSourceLabel(src)}
                                size="small"
                                color="primary"
                                variant="outlined"
                                sx={{ bgcolor: 'white', fontFamily: 'monospace', fontSize: '0.72rem' }}
                              />
                            ))}
                          </Box>
                        )}
                      </Box>
                    ))}
                  </Box>
                </Box>
              )}
            </Paper>
          )}

          <Paper
            elevation={0}
            data-testid="ai-overview-section"
            sx={{ p: 3, border: '1px solid', borderColor: 'grey.300', borderRadius: 2, bgcolor: '#f8fafc' }}
          >
            <Typography
              variant="subtitle1"
              sx={{ display: 'flex', alignItems: 'center', fontWeight: 600, mb: 1.5 }}
            >
              <Bot size={18} style={{ marginRight: 8, color: '#005ea2' }} />
              AI overview
            </Typography>

            <Alert
              severity="warning"
              icon={<AlertTriangle size={18} />}
              sx={{ mb: 2.5 }}
            >
              <strong>{summaryData.disclaimer || DEFAULT_DISCLAIMER}</strong> Summarizes existing records only — does not diagnose or suggest treatment.
            </Alert>

            {aiStatements.length > 0 ? (
              <Box component="ul" sx={{ pl: 2.5, mt: 0, mb: 3 }}>
                {aiStatements.map((stmt, idx) => {
                  const isNotInRecord = stmt.text === 'Not in the record';
                  const isUnverified = !isNotInRecord && stmt.verified === false;

                  return (
                    <Box
                      component="li"
                      key={`ai-${idx}`}
                      sx={{
                        mb: 1.5,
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
                          {stmt.text}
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
                      {stmt.sources && stmt.sources.length > 0 && (
                        <Box sx={{ display: 'flex', flexWrap: 'wrap', gap: 0.75, mt: 0.5 }}>
                          {stmt.sources.map((src, sIdx) => {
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
                      )}
                    </Box>
                  );
                })}
              </Box>
            ) : (
              <Typography variant="body1" sx={{ whiteSpace: 'pre-wrap', mb: 3, lineHeight: 1.6 }}>
                {summaryData.summary}
              </Typography>
            )}

            {summaryData.sources && summaryData.sources.length > 0 && (
              <Box sx={{ mt: 2, pt: 2, borderTop: '1px solid', borderColor: 'grey.200' }}>
                <Typography variant="subtitle2" sx={{ mb: 1, display: 'flex', alignItems: 'center' }}>
                  <FileText size={14} style={{ marginRight: 4 }} />
                  Authoritative Sources Provided:
                </Typography>
                <Box sx={{ display: 'flex', flexWrap: 'wrap', gap: 1 }}>
                  {summaryData.sources.map((source, idx) => (
                    <Chip
                      key={idx}
                      label={formatSourceLabel(source)}
                      size="small"
                      variant="outlined"
                      sx={{ bgcolor: 'white', fontFamily: 'monospace', fontSize: '0.75rem' }}
                    />
                  ))}
                </Box>
              </Box>
            )}

            <Divider sx={{ my: 2 }} />

            <Box sx={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', flexWrap: 'wrap', gap: 1.5 }}>
              <Typography variant="body2" color="text.secondary" sx={{ fontWeight: 500 }}>
                Clinician verification (AI overview):
              </Typography>
              <Box sx={{ display: 'flex', gap: 1 }}>
                <Button
                  size="small"
                  variant={feedbackStatus === 'accurate' ? 'contained' : 'outlined'}
                  color="success"
                  startIcon={<ThumbsUp size={15} />}
                  onClick={() => handleFeedback(true)}
                  disabled={feedbackSubmitting || !summaryData.auditLogId}
                >
                  Mark Accurate
                </Button>
                <Button
                  size="small"
                  variant={feedbackStatus === 'inaccurate' ? 'contained' : 'outlined'}
                  color="error"
                  startIcon={<ThumbsDown size={15} />}
                  onClick={() => handleFeedback(false)}
                  disabled={feedbackSubmitting || !summaryData.auditLogId}
                >
                  Mark Inaccurate
                </Button>
              </Box>
            </Box>

            {feedbackStatus && (
              <Alert severity={feedbackStatus === 'accurate' ? 'success' : 'info'} sx={{ mt: 1.5 }}>
                Feedback saved: marked as {feedbackStatus}.
              </Alert>
            )}
            {feedbackError && (
              <Alert severity="error" sx={{ mt: 1.5 }}>
                {feedbackError}
              </Alert>
            )}

            <Box sx={{ mt: 2, display: 'flex', justifyContent: 'space-between', alignItems: 'center', flexWrap: 'wrap', gap: 1, color: 'text.secondary', fontSize: '0.75rem' }}>
              <Box sx={{ display: 'flex', alignItems: 'center', gap: 1 }}>
                <Typography variant="caption">Model: {summaryData.generatedBy}</Typography>
                {summaryData.cached && (
                  <Chip label="From cache" size="small" color="default" variant="outlined" sx={{ height: 20, fontSize: '0.7rem' }} />
                )}
              </Box>
              <Typography variant="caption">
                {summaryData.generatedAt ? `Generated at ${new Date(summaryData.generatedAt).toLocaleString()}` : ''}
              </Typography>
            </Box>
          </Paper>
        </Box>
      )}
    </Box>
  );
};

export default AiSummaryPanel;
