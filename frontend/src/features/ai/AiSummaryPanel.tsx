import React, { useState } from 'react';
import { Box, Button, TextField, Typography, CircularProgress, Alert, Paper, Chip } from '@mui/material';
import { Bot, FileText, CheckCircle2 } from 'lucide-react';
import api from '../../api/axios';
import type { AiSummaryResponse, AiSummaryRequest } from '../../types';

interface AiSummaryPanelProps {
  patientId: string;
}

const AiSummaryPanel: React.FC<AiSummaryPanelProps> = ({ patientId }) => {
  const [question, setQuestion] = useState('');
  const [summaryData, setSummaryData] = useState<AiSummaryResponse | null>(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const handleGenerate = async () => {
    setLoading(true);
    setError(null);
    try {
      const requestPayload: AiSummaryRequest = { question: question.trim() || undefined };
      const response = await api.post<AiSummaryResponse>(`/api/patients/${patientId}/ai/summary`, requestPayload);
      setSummaryData(response.data);
    } catch (err: any) {
      if (err.response?.status === 503) {
        setError("AI service is currently unavailable.");
      } else {
        setError(err.response?.data?.message || 'An unexpected error occurred while generating AI summary.');
      }
    } finally {
      setLoading(false);
    }
  };

  return (
    <Box sx={{ mt: 2 }}>
      <Typography variant="h6" sx={{ display: 'flex', alignItems: 'center', mb: 2, fontWeight: 600 }}>
        <Bot size={20} style={{ marginRight: 8, color: '#005ea2' }} />
        AI Patient Summary
      </Typography>

      <Typography variant="body2" color="text.secondary" sx={{ mb: 3 }}>
        Generate an AI-assisted summary of the patient's available clinical records. 
        <strong> Not for diagnostic use.</strong>
      </Typography>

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
          <Box sx={{ display: 'flex', alignItems: 'center', mb: 2 }}>
            <CheckCircle2 size={16} color="green" style={{ marginRight: 6 }} />
            <Typography variant="body2" sx={{ fontWeight: 600, color: 'success.main' }}>
              AI-generated summary based on available patient records.
            </Typography>
          </Box>
          
          <Typography variant="body1" sx={{ whiteSpace: 'pre-wrap', mb: 3, lineHeight: 1.6 }}>
            {summaryData.summary}
          </Typography>

          {summaryData.sources && summaryData.sources.length > 0 && (
            <Box sx={{ mt: 3, pt: 2, borderTop: '1px solid', borderColor: 'grey.200' }}>
              <Typography variant="subtitle2" sx={{ mb: 1, display: 'flex', alignItems: 'center' }}>
                <FileText size={14} style={{ marginRight: 4 }} />
                Authoritative Sources Used:
              </Typography>
              <Box sx={{ display: 'flex', flexWrap: 'wrap', gap: 1 }}>
                {summaryData.sources.map((source, idx) => (
                  <Chip 
                    key={idx} 
                    label={`${source.resourceType}: ${source.resourceId}`} 
                    size="small" 
                    variant="outlined" 
                    sx={{ bgcolor: 'white' }}
                  />
                ))}
              </Box>
            </Box>
          )}

          <Box sx={{ mt: 2, display: 'flex', justifyContent: 'space-between', color: 'text.secondary', fontSize: '0.75rem' }}>
            <Typography variant="caption">Model: {summaryData.generatedBy}</Typography>
            <Typography variant="caption">Generated at: {new Date(summaryData.generatedAt).toLocaleString()}</Typography>
          </Box>
        </Paper>
      )}
    </Box>
  );
};

export default AiSummaryPanel;
