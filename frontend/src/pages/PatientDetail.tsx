import React, { useCallback, useEffect, useState } from 'react';
import { useParams, useNavigate } from 'react-router-dom';
import {
  Alert,
  Box,
  Button,
  Card,
  CardContent,
  Checkbox,
  Chip,
  CircularProgress,
  Dialog,
  DialogActions,
  DialogContent,
  DialogTitle,
  FormControl,
  FormControlLabel,
  Grid,
  InputLabel,
  MenuItem,
  Paper,
  Select,
  Tab,
  Tabs,
  TextField,
  Typography,
} from '@mui/material';
import {
  ArrowLeft,
  Activity,
  FileText,
  Pill,
  Clock,
  Bot,
  Calendar,
  Stethoscope,
  ShieldAlert,
  ShieldCheck,
  Lock,
  Trash2,
  UserPlus,
} from 'lucide-react';
import api from '../api/axios';
import { useCurrentUser } from '../context/UserContext';
import type {
  Patient,
  PatientConsent,
  Encounter,
  Observation,
  Medication,
  Appointment,
  Condition,
  Allergy,
  User,
} from '../types';
import AiSummaryPanel from '../features/ai/AiSummaryPanel';
import ObservationTrendCharts from '../components/ObservationTrendCharts';
import {
  calculateAgeYears,
  capitalizeWord,
  formatEncounterClass,
  formatShortDate,
} from '../utils/clinicalFormat';

interface TabPanelProps {
  children?: React.ReactNode;
  index: number;
  value: number;
}

function CustomTabPanel(props: TabPanelProps) {
  const { children, value, index, ...other } = props;
  return (
    <div
      role="tabpanel"
      hidden={value !== index}
      id={`patient-tabpanel-${index}`}
      aria-labelledby={`patient-tab-${index}`}
      {...other}
    >
      {value === index && <Box sx={{ p: { xs: 2, sm: 3 } }}>{children}</Box>}
    </div>
  );
}

function a11yTabProps(index: number) {
  return {
    id: `patient-tab-${index}`,
    'aria-controls': `patient-tabpanel-${index}`,
  };
}

function allergyCriticalityRank(criticality?: string): number {
  const norm = (criticality || '').trim().toLowerCase();
  if (norm === 'high') return 0;
  if (norm === 'low') return 1;
  if (norm) return 2;
  return 3;
}

function sortAllergiesByCriticalityAndDate(list: Allergy[]): Allergy[] {
  return [...list].sort((a, b) => {
    const rankDiff = allergyCriticalityRank(a.criticality) - allergyCriticalityRank(b.criticality);
    if (rankDiff !== 0) return rankDiff;
    const parsedA = a.recordedDate ? Date.parse(a.recordedDate) : Number.NEGATIVE_INFINITY;
    const parsedB = b.recordedDate ? Date.parse(b.recordedDate) : Number.NEGATIVE_INFINITY;
    const safeA = Number.isNaN(parsedA) ? Number.NEGATIVE_INFINITY : parsedA;
    const safeB = Number.isNaN(parsedB) ? Number.NEGATIVE_INFINITY : parsedB;
    if (safeB !== safeA) return safeB - safeA;
    return (a.fhirId || '').localeCompare(b.fhirId || '');
  });
}

const PatientDetail: React.FC = () => {
  const { id } = useParams<{ id: string }>();
  const navigate = useNavigate();
  const { user } = useCurrentUser();

  const [patient, setPatient] = useState<Patient | null>(null);
  const [encounters, setEncounters] = useState<Encounter[]>([]);
  const [observations, setObservations] = useState<Observation[]>([]);
  const [medications, setMedications] = useState<Medication[]>([]);
  const [appointments, setAppointments] = useState<Appointment[]>([]);
  const [conditions, setConditions] = useState<Condition[]>([]);
  const [allergies, setAllergies] = useState<Allergy[]>([]);

  const [loading, setLoading] = useState(true);
  const [syncing, setSyncing] = useState(false);
  const [syncNotice, setSyncNotice] = useState<{ severity: 'success' | 'error'; text: string } | null>(null);
  const [errorStatus, setErrorStatus] = useState<number | null>(null);
  const [errorCode, setErrorCode] = useState<string | null>(null);
  const [error, setError] = useState('');
  const [tabValue, setTabValue] = useState(0);

  // Pilot consent state
  const [consent, setConsent] = useState<PatientConsent | null>(null);
  const [consentDialogOpen, setConsentDialogOpen] = useState(false);
  const [consentChecked, setConsentChecked] = useState(true);
  const [consentNote, setConsentNote] = useState('');
  const [consentSubmitting, setConsentSubmitting] = useState(false);
  const [consentError, setConsentError] = useState<string | null>(null);

  // Admin quick-assign dialog
  const [assignOpen, setAssignOpen] = useState(false);
  const [allUsers, setAllUsers] = useState<User[]>([]);
  const [loadingUsers, setLoadingUsers] = useState(false);
  const [selectedUserId, setSelectedUserId] = useState('');
  const [assignSubmitting, setAssignSubmitting] = useState(false);
  const [assignError, setAssignError] = useState<string | null>(null);

  // Admin permanent delete dialog
  const [deleteOpen, setDeleteOpen] = useState(false);
  const [deleteConfirmText, setDeleteConfirmText] = useState('');
  const [deleteSubmitting, setDeleteSubmitting] = useState(false);
  const [deleteError, setDeleteError] = useState<string | null>(null);

  const isAdmin = Boolean(user?.roles?.includes('ADMIN'));

  const fetchData = useCallback(async () => {
    if (!id) return;
    try {
      setLoading(true);
      setError('');
      setErrorStatus(null);
      setErrorCode(null);
      const [patientRes, encRes, obsRes, medRes, apptRes, condRes, allergyRes] = await Promise.all([
        api.get<Patient>(`/api/patients/${id}`),
        api.get<Encounter[]>(`/api/patients/${id}/clinical/encounters`),
        api.get<Observation[]>(`/api/patients/${id}/clinical/observations`),
        api.get<Medication[]>(`/api/patients/${id}/clinical/medications`),
        api.get<Appointment[]>(`/api/patients/${id}/clinical/appointments`),
        api.get<Condition[]>(`/api/patients/${id}/clinical/conditions`),
        api.get<Allergy[]>(`/api/patients/${id}/clinical/allergies`),
      ]);
      setPatient(patientRes.data);
      setEncounters(encRes.data ?? []);
      setObservations(obsRes.data ?? []);
      setMedications(medRes.data ?? []);
      setAppointments(apptRes.data ?? []);
      setConditions(condRes.data ?? []);
      setAllergies(allergyRes.data ?? []);

      // Fetch consent status softly so existing mocks without /consent keep working
      Promise.resolve(api.get<PatientConsent>(`/api/patients/${id}/consent`))
        .then((res) => {
          if (res?.data) {
            setConsent(res.data);
          }
        })
        .catch(() => {});
    } catch (err: any) {
      const status = err?.response?.status ?? null;
      const code = err?.response?.data?.code ?? null;
      setErrorStatus(status);
      setErrorCode(code);
      if (status === 403 && code === 'CONSENT_REQUIRED') {
        setError(
          err?.response?.data?.message ||
            'Patient consent must be recorded before viewing clinical details or generating an AI summary.'
        );
      } else if (status === 403) {
        setError(
          "You do not have permission to view this patient's records. Only assigned clinicians and administrators can access this chart."
        );
      } else if (status === 404) {
        setError('Patient record was not found.');
      } else {
        setError(err?.response?.data?.message || 'Unable to load patient clinical data. Please try again.');
      }
    } finally {
      setLoading(false);
    }
  }, [id]);

  useEffect(() => {
    setTabValue(0);
    setSyncNotice(null);
    fetchData();
  }, [fetchData]);

  const handleSync = async () => {
    if (!id) return;
    setSyncing(true);
    setSyncNotice(null);
    try {
      await api.post(`/api/patients/${id}/clinical/sync`);
      await fetchData();
      setSyncNotice({ severity: 'success', text: 'Clinical records synced from FHIR.' });
    } catch (err: any) {
      setSyncNotice({
        severity: 'error',
        text: err?.response?.data?.message || 'Failed to sync clinical data. Please try again.',
      });
    } finally {
      setSyncing(false);
    }
  };

  const handleOpenAssign = async () => {
    setAssignOpen(true);
    setAssignError(null);
    setSelectedUserId('');
    if (allUsers.length === 0) {
      setLoadingUsers(true);
      try {
        const res = await api.get<User[]>('/api/admin/users');
        setAllUsers(res.data ?? []);
      } catch (err: any) {
        setAssignError(err?.response?.data?.message || 'Unable to load users.');
      } finally {
        setLoadingUsers(false);
      }
    }
  };

  const handleAssignSubmit = async () => {
    if (!patient || !selectedUserId) return;
    setAssignSubmitting(true);
    setAssignError(null);
    try {
      await api.post(`/api/admin/users/${selectedUserId}/patients/${patient.id}`);
      const targetUser = allUsers.find((u) => u.id === selectedUserId);
      setSyncNotice({
        severity: 'success',
        text: `Assigned ${patient.lastName}, ${patient.firstName} to ${targetUser?.email ?? 'selected user'}.`,
      });
      setAssignOpen(false);
    } catch (err: any) {
      setAssignError(err?.response?.data?.message || 'Failed to assign patient.');
    } finally {
      setAssignSubmitting(false);
    }
  };

  const handleOpenConsentDialog = () => {
    setConsentChecked(consent ? consent.consentRecorded : true);
    setConsentNote(consent?.note || '');
    setConsentError(null);
    setConsentDialogOpen(true);
  };

  const handleSaveConsent = async () => {
    if (!id) return;
    setConsentSubmitting(true);
    setConsentError(null);
    try {
      const res = await api.put<PatientConsent>(`/api/patients/${id}/consent`, {
        consentRecorded: consentChecked,
        note: consentNote.trim() || undefined,
      });
      setConsent(res.data);
      setConsentDialogOpen(false);
      await fetchData();
      setSyncNotice({
        severity: 'success',
        text: consentChecked ? 'Patient consent recorded.' : 'Patient consent status updated.',
      });
    } catch (err: any) {
      setConsentError(err?.response?.data?.message || 'Unable to save consent status.');
    } finally {
      setConsentSubmitting(false);
    }
  };

  const handleDeletePatient = async () => {
    if (!patient || deleteConfirmText.trim() !== 'DELETE') return;
    setDeleteSubmitting(true);
    setDeleteError(null);
    try {
      await api.delete(`/api/admin/patients/${patient.id}`);
      setDeleteOpen(false);
      navigate('/patients', { replace: true });
    } catch (err: any) {
      setDeleteError(err?.response?.data?.message || 'Failed to delete patient data.');
    } finally {
      setDeleteSubmitting(false);
    }
  };

  const renderConsentDialog = () => (
    <Dialog
      open={consentDialogOpen}
      onClose={() => !consentSubmitting && setConsentDialogOpen(false)}
      fullWidth
      maxWidth="xs"
      aria-labelledby="consent-dialog-title"
    >
      <DialogTitle id="consent-dialog-title">Patient Pilot Consent</DialogTitle>
      <DialogContent>
        <Typography variant="body2" color="text.secondary" sx={{ mb: 2 }}>
          Record whether informed consent has been obtained from this patient before accessing clinical records and AI summaries.
        </Typography>
        {consentError && (
          <Alert severity="error" sx={{ mb: 2 }}>
            {consentError}
          </Alert>
        )}
        <FormControlLabel
          control={
            <Checkbox
              checked={consentChecked}
              onChange={(e) => setConsentChecked(e.target.checked)}
              disabled={consentSubmitting}
            />
          }
          label="Patient consent has been obtained and documented"
        />
        <TextField
          id="consent-note-input"
          label="Consent Note (optional)"
          placeholder="e.g., Signed paper form #104 in OPD register"
          fullWidth
          multiline
          minRows={2}
          margin="normal"
          value={consentNote}
          onChange={(e) => setConsentNote(e.target.value)}
          disabled={consentSubmitting}
        />
      </DialogContent>
      <DialogActions sx={{ px: 3, pb: 2 }}>
        <Button onClick={() => setConsentDialogOpen(false)} disabled={consentSubmitting}>
          Cancel
        </Button>
        <Button variant="contained" onClick={handleSaveConsent} disabled={consentSubmitting}>
          {consentSubmitting ? 'Saving...' : 'Save Consent'}
        </Button>
      </DialogActions>
    </Dialog>
  );

  if (loading) {
    return (
      <Box
        role="status"
        sx={{ display: 'flex', flexDirection: 'column', alignItems: 'center', justifyContent: 'center', mt: 10, gap: 1.5 }}
      >
        <CircularProgress />
        <Typography variant="body2" color="text.secondary">
          Loading patient chart...
        </Typography>
      </Box>
    );
  }

  if (errorStatus === 403 && errorCode === 'CONSENT_REQUIRED') {
    return (
      <Box>
        <Button
          startIcon={<ArrowLeft size={16} aria-hidden="true" />}
          onClick={() => navigate('/patients')}
          sx={{ mb: 2 }}
        >
          Back to Patients
        </Button>
        <Alert
          severity="warning"
          icon={<ShieldCheck size={20} aria-hidden="true" />}
          data-testid="consent-required-alert"
          sx={{ p: 2 }}
          action={
            <Button color="inherit" variant="outlined" size="small" onClick={handleOpenConsentDialog}>
              Record Consent
            </Button>
          }
        >
          <Typography variant="subtitle1" sx={{ fontWeight: 700, mb: 0.5 }}>
            Patient Consent Required
          </Typography>
          <Typography variant="body2">{error}</Typography>
        </Alert>
        {renderConsentDialog()}
      </Box>
    );
  }

  if (errorStatus === 403) {
    return (
      <Box>
        <Button
          startIcon={<ArrowLeft size={16} aria-hidden="true" />}
          onClick={() => navigate('/patients')}
          sx={{ mb: 2 }}
        >
          Back to Patients
        </Button>
        <Alert
          severity="error"
          icon={<Lock size={20} aria-hidden="true" />}
          data-testid="access-denied-alert"
          sx={{ p: 2 }}
        >
          <Typography variant="subtitle1" sx={{ fontWeight: 700, mb: 0.5 }}>
            Access Denied (403)
          </Typography>
          <Typography variant="body2">{error}</Typography>
        </Alert>
      </Box>
    );
  }

  if (error || !patient) {
    return (
      <Box>
        <Button
          startIcon={<ArrowLeft size={16} aria-hidden="true" />}
          onClick={() => navigate('/patients')}
          sx={{ mb: 2 }}
        >
          Back to Patients
        </Button>
        <Alert
          severity="error"
          action={
            <Button color="inherit" size="small" onClick={fetchData}>
              Retry
            </Button>
          }
        >
          {error || 'Patient not found'}
        </Alert>
      </Box>
    );
  }

  const age = calculateAgeYears(patient.birthDate);
  const sortedAllergies = sortAllergiesByCriticalityAndDate(allergies);
  const hasHighCriticalityAllergy = sortedAllergies.some((a) => a.criticality?.toLowerCase() === 'high');

  return (
    <Box>
      {/* Top Patient Header: Name, Age, Sex, Patient ID + Actions */}
      <Paper
        elevation={0}
        data-testid="patient-header"
        sx={{
          p: { xs: 2, sm: 2.5 },
          mb: 2,
          border: '1px solid',
          borderColor: 'grey.200',
          borderRadius: 2,
          bgcolor: '#ffffff',
        }}
      >
        <Box
          sx={{
            display: 'flex',
            justifyContent: 'space-between',
            alignItems: { xs: 'flex-start', md: 'center' },
            flexDirection: { xs: 'column', md: 'row' },
            gap: 2,
          }}
        >
          <Box sx={{ display: 'flex', flexDirection: 'column', gap: 1 }}>
            <Box sx={{ display: 'flex', alignItems: 'center', flexWrap: 'wrap', gap: 1.5 }}>
              <Button
                startIcon={<ArrowLeft size={16} aria-hidden="true" />}
                onClick={() => navigate('/patients')}
                color="inherit"
                size="small"
                aria-label="Back to Patients"
                sx={{ minWidth: 'auto', px: 1 }}
              >
                Back
              </Button>
              <Typography variant="h4" component="h1" sx={{ fontWeight: 700 }}>
                {patient.lastName}, {patient.firstName}
              </Typography>
            </Box>

            <Box
              sx={{
                display: 'flex',
                flexWrap: 'wrap',
                alignItems: 'center',
                gap: 1.5,
                pl: { xs: 0, sm: 1 },
              }}
            >
              <Chip
                size="small"
                variant="outlined"
                label={`Age: ${age !== null ? `${age} yrs` : 'Unknown'}${patient.birthDate ? ` (DOB: ${patient.birthDate})` : ''}`}
                sx={{ fontWeight: 500 }}
              />
              <Chip
                size="small"
                variant="outlined"
                label={`Sex: ${capitalizeWord(patient.gender)}`}
                sx={{ fontWeight: 500 }}
              />
              <Chip
                size="small"
                variant="outlined"
                label={`Patient ID: ${patient.fhirId}`}
                sx={{ fontFamily: 'monospace', fontWeight: 500, bgcolor: 'grey.50' }}
              />
            </Box>
          </Box>

          <Box sx={{ display: 'flex', flexWrap: 'wrap', gap: 1 }}>
            <Button
              variant="outlined"
              size="small"
              color={consent?.consentRecorded ? 'success' : 'inherit'}
              startIcon={<ShieldCheck size={16} aria-hidden="true" />}
              onClick={handleOpenConsentDialog}
            >
              {consent?.consentRecorded ? 'Consent Recorded' : 'Record Consent'}
            </Button>
            {isAdmin && (
              <Button
                variant="outlined"
                size="small"
                startIcon={<UserPlus size={16} aria-hidden="true" />}
                onClick={handleOpenAssign}
              >
                Assign User
              </Button>
            )}
            <Button
              variant="outlined"
              size="small"
              startIcon={syncing ? <CircularProgress size={16} /> : <Activity size={16} aria-hidden="true" />}
              onClick={handleSync}
              disabled={syncing}
            >
              {syncing ? 'Syncing...' : 'Sync Clinical Data'}
            </Button>
            {isAdmin && (
              <Button
                variant="outlined"
                color="error"
                size="small"
                startIcon={<Trash2 size={16} aria-hidden="true" />}
                onClick={() => {
                  setDeleteConfirmText('');
                  setDeleteError(null);
                  setDeleteOpen(true);
                }}
              >
                Delete Patient
              </Button>
            )}
          </Box>
        </Box>
      </Paper>

      {syncNotice && (
        <Alert
          severity={syncNotice.severity}
          onClose={() => setSyncNotice(null)}
          sx={{ mb: 2 }}
        >
          {syncNotice.text}
        </Alert>
      )}

      {/* Prominent Allergies Banner right under Patient Header */}
      <Box sx={{ mb: 2.5 }} data-testid="allergy-banner">
        {sortedAllergies.length === 0 ? (
          <Alert severity="info" icon={<ShieldAlert size={18} aria-hidden="true" />}>
            <strong>Allergies:</strong> No allergy information recorded
          </Alert>
        ) : (
          <Alert
            severity={hasHighCriticalityAllergy ? 'error' : 'warning'}
            icon={<ShieldAlert size={18} aria-hidden="true" />}
          >
            <Box sx={{ display: 'flex', alignItems: 'center', flexWrap: 'wrap', gap: 1 }}>
              <Typography variant="body2" sx={{ fontWeight: 700, mr: 0.5 }}>
                Allergies:
              </Typography>
              {sortedAllergies.map((allergy) => {
                const isHigh = allergy.criticality?.toLowerCase() === 'high';
                const labelBase = allergy.substanceDisplay || allergy.substanceCode || 'Unknown substance';
                const crit = allergy.criticality ? ` (${allergy.criticality})` : '';
                const reaction = allergy.reactionText ? ` — ${allergy.reactionText}` : '';
                return (
                  <Chip
                    key={allergy.id}
                    data-testid={`allergy-chip-${isHigh ? 'high' : 'standard'}`}
                    label={`${labelBase}${crit}${reaction}`}
                    size="small"
                    color={isHigh ? 'error' : 'warning'}
                    variant="filled"
                    sx={{ fontWeight: 600 }}
                  />
                );
              })}
            </Box>
          </Alert>
        )}
      </Box>

      {/* Main Clinical Tabs: Summary, Conditions, Visits, Vitals and Labs, Medications, Appointments */}
      <Card elevation={0}>
        <CardContent sx={{ p: 0, '&:last-child': { pb: 0 } }}>
          <Box sx={{ borderBottom: 1, borderColor: 'divider', px: { xs: 1, sm: 2 } }}>
            <Tabs
              value={tabValue}
              onChange={(_, v) => setTabValue(v)}
              variant="scrollable"
              scrollButtons="auto"
              allowScrollButtonsMobile
              aria-label="Patient clinical chart tabs"
            >
              <Tab icon={<Bot size={17} aria-hidden="true" />} iconPosition="start" label="Summary" {...a11yTabProps(0)} />
              <Tab icon={<Stethoscope size={17} aria-hidden="true" />} iconPosition="start" label={`Conditions (${conditions.length})`} {...a11yTabProps(1)} />
              <Tab icon={<FileText size={17} aria-hidden="true" />} iconPosition="start" label={`Visits (${encounters.length})`} {...a11yTabProps(2)} />
              <Tab icon={<Activity size={17} aria-hidden="true" />} iconPosition="start" label={`Vitals and Labs (${observations.length})`} {...a11yTabProps(3)} />
              <Tab icon={<Pill size={17} aria-hidden="true" />} iconPosition="start" label={`Medications (${medications.length})`} {...a11yTabProps(4)} />
              <Tab icon={<Calendar size={17} aria-hidden="true" />} iconPosition="start" label={`Appointments (${appointments.length})`} {...a11yTabProps(5)} />
            </Tabs>
          </Box>

          {/* Tab 0: Summary */}
          <CustomTabPanel value={tabValue} index={0}>
            <AiSummaryPanel patientId={patient.id} />
          </CustomTabPanel>

          {/* Tab 1: Conditions */}
          <CustomTabPanel value={tabValue} index={1}>
            {conditions.length === 0 ? (
              <Alert severity="info" variant="outlined">
                No conditions recorded for this patient.
              </Alert>
            ) : (
              <Box>
                {conditions.map((cond) => (
                  <Paper key={cond.id} sx={{ p: 2, mb: 2, bgcolor: 'grey.50', border: '1px solid', borderColor: 'grey.200' }} elevation={0}>
                    <Box sx={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', flexWrap: 'wrap', gap: 1 }}>
                      <Typography variant="subtitle1" sx={{ fontWeight: 600 }}>
                        {cond.display || cond.code || 'Condition'}
                      </Typography>
                      <Box sx={{ display: 'flex', gap: 0.75, flexWrap: 'wrap' }}>
                        {cond.clinicalStatus && (
                          <Chip
                            label={cond.clinicalStatus}
                            size="small"
                            color={cond.clinicalStatus.toLowerCase() === 'active' ? 'primary' : 'default'}
                            variant="outlined"
                            sx={{ textTransform: 'capitalize' }}
                          />
                        )}
                        {cond.verificationStatus && (
                          <Chip
                            label={cond.verificationStatus}
                            size="small"
                            variant="outlined"
                            sx={{ textTransform: 'capitalize' }}
                          />
                        )}
                      </Box>
                    </Box>
                    <Box sx={{ display: 'flex', flexWrap: 'wrap', gap: 2, mt: 1 }}>
                      {cond.code && (
                        <Typography variant="body2" color="text.secondary">
                          Code: {cond.code}
                        </Typography>
                      )}
                      {cond.onsetDate && (
                        <Typography variant="body2" color="text.secondary">
                          Onset: {formatShortDate(cond.onsetDate)}
                        </Typography>
                      )}
                      {cond.recordedDate && (
                        <Typography variant="body2" color="text.secondary">
                          Recorded: {formatShortDate(cond.recordedDate)}
                        </Typography>
                      )}
                    </Box>
                  </Paper>
                ))}
              </Box>
            )}
          </CustomTabPanel>

          {/* Tab 2: Visits */}
          <CustomTabPanel value={tabValue} index={2}>
            {encounters.length === 0 ? (
              <Alert severity="info" variant="outlined">
                No visits recorded for this patient.
              </Alert>
            ) : (
              <Box>
                {encounters.map((enc) => (
                  <Paper key={enc.id} sx={{ p: 2, mb: 2, bgcolor: 'grey.50', border: '1px solid', borderColor: 'grey.200' }} elevation={0}>
                    <Box sx={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', flexWrap: 'wrap', gap: 1 }}>
                      <Typography variant="subtitle1" sx={{ fontWeight: 600 }}>
                        {formatEncounterClass(enc.classCode)}
                      </Typography>
                      {enc.status && (
                        <Chip
                          label={enc.status}
                          size="small"
                          variant="outlined"
                          color="primary"
                          sx={{ textTransform: 'capitalize' }}
                        />
                      )}
                    </Box>
                    <Typography variant="body2" color="text.secondary" sx={{ display: 'flex', alignItems: 'center', mt: 1 }}>
                      <Clock size={14} aria-hidden="true" style={{ marginRight: 6 }} />
                      {enc.startTime ? new Date(enc.startTime).toLocaleString() : 'Date unavailable'}
                    </Typography>
                  </Paper>
                ))}
              </Box>
            )}
          </CustomTabPanel>

          {/* Tab 3: Vitals and Labs */}
          <CustomTabPanel value={tabValue} index={3}>
            {observations.length === 0 ? (
              <Alert severity="info" variant="outlined">
                No vitals or lab observations recorded for this patient.
              </Alert>
            ) : (
              <Box>
                <ObservationTrendCharts observations={observations} />

                <Typography variant="subtitle1" sx={{ fontWeight: 700, mb: 1.5 }}>
                  Recorded Observations
                </Typography>
                <Grid container spacing={2}>
                  {observations.map((obs) => (
                    <Grid size={{ xs: 12, sm: 6, lg: 4 }} key={obs.id}>
                      <Paper
                        sx={{
                          p: 2,
                          border: '1px solid',
                          borderColor: 'grey.200',
                          height: '100%',
                          bgcolor: '#ffffff',
                        }}
                        elevation={0}
                      >
                        <Typography variant="body2" color="text.secondary" sx={{ fontWeight: 500 }}>
                          {obs.codeDisplay || obs.code || 'Observation'}
                        </Typography>
                        <Box sx={{ display: 'flex', alignItems: 'baseline', flexWrap: 'wrap', gap: 0.75, mt: 0.5 }}>
                          <Typography variant="h5" sx={{ fontWeight: 700, color: 'text.primary', wordBreak: 'break-word' }}>
                            {obs.value}
                          </Typography>
                          {obs.unit && (
                            <Typography variant="body2" color="text.secondary">
                              {obs.unit}
                            </Typography>
                          )}
                        </Box>
                        <Typography variant="caption" color="text.secondary" sx={{ display: 'block', mt: 0.75 }}>
                          {obs.effectiveTime ? formatShortDate(obs.effectiveTime) : 'Date not recorded'}
                        </Typography>
                      </Paper>
                    </Grid>
                  ))}
                </Grid>
              </Box>
            )}
          </CustomTabPanel>

          {/* Tab 4: Medications */}
          <CustomTabPanel value={tabValue} index={4}>
            {medications.length === 0 ? (
              <Alert severity="info" variant="outlined">
                No medications recorded for this patient.
              </Alert>
            ) : (
              <Box>
                {medications.map((med) => (
                  <Paper
                    key={med.id}
                    elevation={0}
                    sx={{ p: 2, mb: 1.5, bgcolor: 'grey.50', border: '1px solid', borderColor: 'grey.200' }}
                  >
                    <Box sx={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', flexWrap: 'wrap', gap: 1 }}>
                      <Typography variant="subtitle1" sx={{ fontWeight: 600 }}>
                        {med.medicationDisplay || med.medicationCode || 'Medication'}
                      </Typography>
                      {med.status && (
                        <Chip
                          label={med.status}
                          size="small"
                          variant="outlined"
                          sx={{ textTransform: 'capitalize' }}
                        />
                      )}
                    </Box>
                    {med.dosageInstruction && (
                      <Typography variant="body1" sx={{ mt: 0.75, fontWeight: 500 }}>
                        Dosage: {med.dosageInstruction}
                      </Typography>
                    )}
                    <Typography variant="body2" color="text.secondary" sx={{ mt: 0.5 }}>
                      Authored: {med.authoredOn ? formatShortDate(med.authoredOn) : 'Unknown'}
                    </Typography>
                  </Paper>
                ))}
              </Box>
            )}
          </CustomTabPanel>

          {/* Tab 5: Appointments */}
          <CustomTabPanel value={tabValue} index={5}>
            {appointments.length === 0 ? (
              <Alert severity="info" variant="outlined">
                No appointments recorded for this patient.
              </Alert>
            ) : (
              <Box>
                {appointments.map((appt) => (
                  <Paper key={appt.id} sx={{ p: 2, mb: 2, bgcolor: 'grey.50', border: '1px solid', borderColor: 'grey.200' }} elevation={0}>
                    <Box sx={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', flexWrap: 'wrap', gap: 1 }}>
                      <Typography variant="subtitle1" sx={{ fontWeight: 600 }}>
                        {appt.description || 'Appointment'}
                      </Typography>
                      {appt.status && (
                        <Chip
                          label={appt.status}
                          size="small"
                          color={appt.status.toLowerCase() === 'booked' ? 'primary' : 'default'}
                          variant="outlined"
                          sx={{ textTransform: 'capitalize' }}
                        />
                      )}
                    </Box>
                    <Typography variant="body2" color="text.secondary" sx={{ display: 'flex', alignItems: 'center', mt: 1 }}>
                      <Clock size={14} aria-hidden="true" style={{ marginRight: 6 }} />
                      {appt.startTime ? new Date(appt.startTime).toLocaleString() : 'Time not scheduled'}
                      {appt.endTime ? ` — ${new Date(appt.endTime).toLocaleTimeString()}` : ''}
                    </Typography>
                  </Paper>
                ))}
              </Box>
            )}
          </CustomTabPanel>
        </CardContent>
      </Card>

      {/* Admin Quick-Assign Dialog */}
      <Dialog
        open={assignOpen}
        onClose={() => !assignSubmitting && setAssignOpen(false)}
        fullWidth
        maxWidth="xs"
        aria-labelledby="detail-assign-dialog-title"
      >
        <DialogTitle id="detail-assign-dialog-title">Assign Patient Access</DialogTitle>
        <DialogContent>
          <Typography variant="body2" color="text.secondary" sx={{ mb: 2 }}>
            Grant access to <strong>{patient.lastName}, {patient.firstName}</strong> ({patient.fhirId})
          </Typography>
          {assignError && (
            <Alert severity="error" sx={{ mb: 2 }}>
              {assignError}
            </Alert>
          )}
          {loadingUsers ? (
            <Box sx={{ display: 'flex', alignItems: 'center', gap: 1.5, py: 2 }}>
              <CircularProgress size={20} />
              <Typography variant="body2">Loading users...</Typography>
            </Box>
          ) : (
            <FormControl fullWidth size="small" sx={{ mt: 1 }}>
              <InputLabel id="detail-assign-user-label">Select User</InputLabel>
              <Select
                labelId="detail-assign-user-label"
                id="detail-assign-user-select"
                label="Select User"
                value={selectedUserId}
                onChange={(e) => setSelectedUserId(e.target.value)}
                disabled={assignSubmitting}
              >
                {allUsers.map((u) => (
                  <MenuItem key={u.id} value={u.id}>
                    {u.firstName} {u.lastName} ({u.email}) — {u.roles.join(', ')}
                  </MenuItem>
                ))}
              </Select>
            </FormControl>
          )}
        </DialogContent>
        <DialogActions sx={{ px: 3, pb: 2 }}>
          <Button onClick={() => setAssignOpen(false)} disabled={assignSubmitting}>
            Cancel
          </Button>
          <Button
            variant="contained"
            onClick={handleAssignSubmit}
            disabled={!selectedUserId || assignSubmitting || loadingUsers}
          >
            {assignSubmitting ? 'Assigning...' : 'Assign'}
          </Button>
        </DialogActions>
      </Dialog>

      {renderConsentDialog()}

      {/* Admin Permanent Patient Deletion Dialog */}
      <Dialog
        open={deleteOpen}
        onClose={() => !deleteSubmitting && setDeleteOpen(false)}
        fullWidth
        maxWidth="xs"
        aria-labelledby="delete-patient-dialog-title"
      >
        <DialogTitle id="delete-patient-dialog-title" sx={{ color: 'error.main' }}>
          Permanently Delete Patient Data
        </DialogTitle>
        <DialogContent>
          <Typography variant="body2" sx={{ mb: 2 }}>
            This permanently erases <strong>{patient.lastName}, {patient.firstName}</strong> ({patient.fhirId}) and all clinical records, AI summaries, clinician feedback, consent records, and assignments. Only a non-PHI deletion audit timestamp is retained.
          </Typography>
          {deleteError && (
            <Alert severity="error" sx={{ mb: 2 }}>
              {deleteError}
            </Alert>
          )}
          <TextField
            id="confirm-delete-input"
            label='Type "DELETE" to confirm'
            fullWidth
            size="small"
            value={deleteConfirmText}
            onChange={(e) => setDeleteConfirmText(e.target.value)}
            disabled={deleteSubmitting}
          />
        </DialogContent>
        <DialogActions sx={{ px: 3, pb: 2 }}>
          <Button onClick={() => setDeleteOpen(false)} disabled={deleteSubmitting}>
            Cancel
          </Button>
          <Button
            variant="contained"
            color="error"
            onClick={handleDeletePatient}
            disabled={deleteConfirmText.trim() !== 'DELETE' || deleteSubmitting}
          >
            {deleteSubmitting ? 'Deleting...' : 'Delete Permanently'}
          </Button>
        </DialogActions>
      </Dialog>
    </Box>
  );
};

export default PatientDetail;
