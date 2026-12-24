import React, { useState } from 'react';
import { Box, Button, TextField, Typography, CircularProgress, Alert, Paper, Chip, Divider, Tooltip } from '@mui/material';
import { Bot, FileText, ThumbsUp, ThumbsDown, AlertTriangle } from 'lucide-react';
import api from '../../api/axios';
import type { AiSummaryResponse, AiSummaryRequest, AiSourceReference } from '../../types';

interface AiSummaryPanelProps {
  patientId: string;
}

const DEFAULT_DISCLAIMER = 'AI-generated summary. Verify against the source records.';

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

const AiSummaryPanel: React.FC<AiSummaryPanelProps> = ({ patientId }) => {
  const [question, setQuestion] = useState('');
  const [summaryData, setSummaryData] = useState<AiSummaryResponse | null>(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [feedbackSubmitting, setFeedbackSubmitting] = useState(false);
  const [feedbackStatus, setFeedbackStatus] = useState<'accurate' | 'inaccurate' | null>(null);
  const [feedbackError, setFeedbackError] = useState<string | null>(null);

  const handleGenerate = async () => {
    setLoading(true);
    setError(null);
    setFeedbackStatus(null);
    setFeedbackError(null);
    try {
      const requestPayload: AiSummaryRequest = { question: question.trim() || undefined };
      const response = await api.post<AiSummaryResponse>(`/api/patients/${patientId}/ai/summary`, requestPayload);
      setSummaryData(response.data);
    } catch (err: any) {
      if (err.response?.status === 503) {
        setError('AI service is currently unavailable.');
      } else {
        setError(err.response?.data?.message || 'An unexpected error occurred while generating AI summary.');
      }
    } finally {
      setLoading(false);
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

  const hasStatements = Boolean(summaryData?.statements && summaryData.statements.length > 0);

  return (
    <Box sx={{ mt: 2 }}>
      <Typography variant="h6" sx={{ display: 'flex', alignItems: 'center', mb: 1.5, fontWeight: 600 }}>
        <Bot size={20} style={{ marginRight: 8, color: '#005ea2' }} />
        AI Patient Summary
      </Typography>

      <Alert
        severity="warning"
        icon={<AlertTriangle size={18} />}
        sx={{ mb: 2.5 }}
      >
        <strong>{summaryData?.disclaimer || DEFAULT_DISCLAIMER}</strong> Summarizes existing records only — does not diagnose or suggest treatment.
      </Alert>

      <Box sx={{ display: 'flex', gap: 2, mb: 3 }}>
        <TextField
          fullWidth
          size="small"
          placeholder="Optional: Ask a specific question (e.g. 'Summarize recent observations')"
          value={question}
          onChange={(e) => setQuestion(e.target.value)}
          disabled={loading}
        />
        <Button
          variant="contained"
          onClick={handleGenerate}
          disabled={loading}
          sx={{ minWidth: 160 }}
        >
          {loading ? <CircularProgress size={20} color="inherit" /> : 'Generate Summary'}
        </Button>
      </Box>

      {error && (
        <Alert severity="warning" sx={{ mb: 3 }}>
          {error}
        </Alert>
      )}

      {summaryData && (
        <Paper elevation={0} sx={{ p: 3, border: '1px solid', borderColor: 'grey.300', borderRadius: 2, bgcolor: '#f8fafc' }}>
          {hasStatements ? (
            <Box component="ul" sx={{ pl: 2.5, mt: 0, mb: 3 }}>
              {summaryData.statements!.map((stmt, idx) => {
                const isNotInRecord = stmt.text === 'Not in the record';
                const isUnverified = !isNotInRecord && stmt.verified === false;

                return (
                  <Box
                    component="li"
                    key={idx}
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
              Clinician verification:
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

          <Box sx={{ mt: 2, display: 'flex', justifyContent: 'space-between', color: 'text.secondary', fontSize: '0.75rem' }}>
            <Typography variant="caption">Model: {summaryData.generatedBy}</Typography>
            <Typography variant="caption">
              {summaryData.generatedAt ? `Generated at: ${new Date(summaryData.generatedAt).toLocaleString()}` : ''}
            </Typography>
          </Box>
        </Paper>
      )}
    </Box>
  );
};

export default AiSummaryPanel;
