import React, { useEffect, useState } from 'react';
import { useParams, useNavigate } from 'react-router-dom';
import {
  Box, Typography, Paper, Grid, Card, CardContent,
  Button, CircularProgress, Alert, Tabs, Tab, Chip
} from '@mui/material';
import {
  ArrowLeft, User, Activity, FileText, Pill, Clock, Bot, Calendar,
  Stethoscope, ShieldAlert
} from 'lucide-react';
import api from '../api/axios';
import type { Patient, Encounter, Observation, Medication, Appointment, Condition, Allergy } from '../types';
import AiSummaryPanel from '../features/ai/AiSummaryPanel';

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
      id={`simple-tabpanel-${index}`}
      aria-labelledby={`simple-tab-${index}`}
      {...other}
    >
      {value === index && (
        <Box sx={{ p: 3 }}>
          {children}
        </Box>
      )}
    </div>
  );
}

const PatientDetail: React.FC = () => {
  const { id } = useParams<{ id: string }>();
  const navigate = useNavigate();

  const [patient, setPatient] = useState<Patient | null>(null);
  const [encounters, setEncounters] = useState<Encounter[]>([]);
  const [observations, setObservations] = useState<Observation[]>([]);
  const [medications, setMedications] = useState<Medication[]>([]);
  const [appointments, setAppointments] = useState<Appointment[]>([]);
  const [conditions, setConditions] = useState<Condition[]>([]);
  const [allergies, setAllergies] = useState<Allergy[]>([]);

  const [loading, setLoading] = useState(true);
  const [syncing, setSyncing] = useState(false);
  const [error, setError] = useState('');
  const [tabValue, setTabValue] = useState(0);

  const fetchData = async () => {
    try {
      setLoading(true);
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
      setEncounters(encRes.data);
      setObservations(obsRes.data);
      setMedications(medRes.data);
      setAppointments(apptRes.data);
      setConditions(condRes.data);
      setAllergies(allergyRes.data);
    } catch (err: any) {
      setError(err.response?.data?.message || 'Failed to load patient data');
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    if (id) fetchData();
  }, [id]);

  const handleSync = async () => {
    setSyncing(true);
    try {
      await api.post(`/api/patients/${id}/clinical/sync`);
      await fetchData();
    } catch (err) {
      console.error('Failed to sync clinical data', err);
    } finally {
      setSyncing(false);
    }
  };

  if (loading) {
    return <Box sx={{ display: 'flex', justifyContent: 'center', mt: 10 }}><CircularProgress /></Box>;
  }

  if (error || !patient) {
    return (
      <Box>
        <Button startIcon={<ArrowLeft size={16} />} onClick={() => navigate('/patients')} sx={{ mb: 2 }}>
          Back to Patients
        </Button>
        <Alert severity="error">{error || 'Patient not found'}</Alert>
      </Box>
    );
  }

  return (
    <Box>
      <Box sx={{ display: 'flex', alignItems: 'center', mb: 3 }}>
        <Button
          startIcon={<ArrowLeft size={16} />}
          onClick={() => navigate('/patients')}
          color="inherit"
          sx={{ mr: 2 }}
        >
          Back
        </Button>
        <Typography variant="h4" sx={{ flexGrow: 1, fontWeight: 700 }}>
          {patient.lastName}, {patient.firstName}
        </Typography>
        <Button
          variant="outlined"
          startIcon={syncing ? <CircularProgress size={16} /> : <Activity size={16} />}
          onClick={handleSync}
          disabled={syncing}
        >
          Sync Clinical Data
        </Button>
      </Box>

      <Box sx={{ mb: 3 }} data-testid="allergy-banner">
        {allergies.length === 0 ? (
          <Alert severity="info" icon={<ShieldAlert size={18} />}>
            <strong>Allergies:</strong> No allergy information recorded
          </Alert>
        ) : (
          <Alert
            severity={allergies.some(a => a.criticality?.toLowerCase() === 'high') ? 'error' : 'warning'}
            icon={<ShieldAlert size={18} />}
          >
            <Box sx={{ display: 'flex', alignItems: 'center', flexWrap: 'wrap', gap: 1 }}>
              <Typography variant="body2" sx={{ fontWeight: 700, mr: 0.5 }}>
                Allergies:
              </Typography>
              {allergies.map(allergy => {
                const labelBase = allergy.substanceDisplay || allergy.substanceCode || 'Unknown substance';
                const crit = allergy.criticality ? ` (${allergy.criticality})` : '';
                const reaction = allergy.reactionText ? ` — ${allergy.reactionText}` : '';
                return (
                  <Chip
                    key={allergy.id}
                    label={`${labelBase}${crit}${reaction}`}
                    size="small"
                    color={allergy.criticality?.toLowerCase() === 'high' ? 'error' : 'warning'}
                    variant="filled"
                    sx={{ fontWeight: 600 }}
                  />
                );
              })}
            </Box>
          </Alert>
        )}
      </Box>

      <Grid container spacing={3} sx={{ mb: 4 }}>
        <Grid size={{ xs: 12, md: 4 }}>
          <Card elevation={0}>
            <CardContent>
              <Box sx={{ display: 'flex', alignItems: 'center', mb: 2, color: 'text.secondary' }}>
                <User size={20} style={{ marginRight: 8 }} />
                <Typography variant="h6">Demographics</Typography>
              </Box>
              <Typography variant="body2" color="text.secondary">DOB</Typography>
              <Typography variant="body1" sx={{ mb: 1, fontWeight: 500 }}>{patient.birthDate}</Typography>

              <Typography variant="body2" color="text.secondary">Gender</Typography>
              <Typography variant="body1" sx={{ mb: 1, fontWeight: 500, textTransform: 'capitalize' }}>{patient.gender}</Typography>

              <Typography variant="body2" color="text.secondary">FHIR ID</Typography>
              <Typography variant="body2" sx={{ fontFamily: 'monospace', bgcolor: 'grey.100', p: 0.5, borderRadius: 1, display: 'inline-block' }}>
                {patient.fhirId}
              </Typography>
            </CardContent>
          </Card>
        </Grid>

        <Grid size={{ xs: 12, md: 8 }}>
          <Card elevation={0} sx={{ height: '100%' }}>
            <CardContent>
              <Box sx={{ borderBottom: 1, borderColor: 'divider' }}>
                <Tabs value={tabValue} onChange={(_, v) => setTabValue(v)} variant="scrollable" scrollButtons="auto">
                  <Tab icon={<FileText size={18} />} iconPosition="start" label="Encounters" />
                  <Tab icon={<Activity size={18} />} iconPosition="start" label="Vitals & Labs" />
                  <Tab icon={<Pill size={18} />} iconPosition="start" label="Medications" />
                  <Tab icon={<Stethoscope size={18} />} iconPosition="start" label="Conditions" />
                  <Tab icon={<ShieldAlert size={18} />} iconPosition="start" label="Allergies" />
                  <Tab icon={<Calendar size={18} />} iconPosition="start" label="Appointments" />
                  <Tab icon={<Bot size={18} />} iconPosition="start" label="AI Summary" />
                </Tabs>
              </Box>

              <CustomTabPanel value={tabValue} index={0}>
                {encounters.length === 0 ? (
                  <Typography color="text.secondary">No encounters recorded.</Typography>
                ) : (
                  <Box>
                    {encounters.map(enc => (
                      <Paper key={enc.id} sx={{ p: 2, mb: 2, bgcolor: 'grey.50' }} elevation={0}>
                        <Box sx={{ display: 'flex', justifyContent: 'space-between' }}>
                          <Typography variant="subtitle1" sx={{ fontWeight: 600 }}>Encounter</Typography>
                          <Typography variant="body2" sx={{ color: 'primary.main', fontWeight: 500, textTransform: 'capitalize' }}>{enc.status}</Typography>
                        </Box>
                        <Typography variant="body2" color="text.secondary" sx={{ display: 'flex', alignItems: 'center', mt: 1 }}>
                          <Clock size={14} style={{ marginRight: 4 }} />
                          {new Date(enc.startTime).toLocaleString()}
                        </Typography>
                      </Paper>
                    ))}
                  </Box>
                )}
              </CustomTabPanel>

              <CustomTabPanel value={tabValue} index={1}>
                {observations.length === 0 ? (
                  <Typography color="text.secondary">No observations recorded.</Typography>
                ) : (
                  <Grid container spacing={2}>
                    {observations.map(obs => (
                      <Grid size={{ xs: 12, sm: 6 }} key={obs.id}>
                        <Paper sx={{ p: 2, border: '1px solid', borderColor: 'grey.200' }} elevation={0}>
                          <Typography variant="body2" color="text.secondary">{obs.codeDisplay}</Typography>
                          <Box sx={{ display: 'flex', alignItems: 'baseline', mt: 0.5 }}>
                            <Typography variant="h5" sx={{ fontWeight: 700, mr: 0.5 }}>{obs.value}</Typography>
                            <Typography variant="body2" color="text.secondary">{obs.unit}</Typography>
                          </Box>
                        </Paper>
                      </Grid>
                    ))}
                  </Grid>
                )}
              </CustomTabPanel>

              <CustomTabPanel value={tabValue} index={2}>
                {medications.length === 0 ? (
                  <Typography color="text.secondary">No active medications.</Typography>
                ) : (
                  <Box>
                    {medications.map(med => (
                      <Box key={med.id} sx={{ py: 1.5, borderBottom: '1px solid', borderColor: 'grey.200', '&:last-child': { border: 0 } }}>
                        <Box sx={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', gap: 1 }}>
                          <Typography variant="subtitle2">{med.medicationDisplay}</Typography>
                          {med.status && (
                            <Chip label={med.status} size="small" variant="outlined" sx={{ textTransform: 'capitalize' }} />
                          )}
                        </Box>
                        {med.dosageInstruction && (
                          <Typography variant="body2" sx={{ mt: 0.5, fontWeight: 500 }}>
                            Dosage: {med.dosageInstruction}
                          </Typography>
                        )}
                        <Typography variant="body2" color="text.secondary">
                          Authored: {med.authoredOn ? new Date(med.authoredOn).toLocaleDateString() : 'Unknown'}
                        </Typography>
                      </Box>
                    ))}
                  </Box>
                )}
              </CustomTabPanel>

              <CustomTabPanel value={tabValue} index={3}>
                {conditions.length === 0 ? (
                  <Typography color="text.secondary">No conditions recorded.</Typography>
                ) : (
                  <Box>
                    {conditions.map(cond => (
                      <Paper key={cond.id} sx={{ p: 2, mb: 2, bgcolor: 'grey.50' }} elevation={0}>
                        <Box sx={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', flexWrap: 'wrap', gap: 1 }}>
                          <Typography variant="subtitle1" sx={{ fontWeight: 600 }}>
                            {cond.display || cond.code || 'Condition'}
                          </Typography>
                          <Box sx={{ display: 'flex', gap: 0.75 }}>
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
                            <Typography variant="body2" color="text.secondary">Code: {cond.code}</Typography>
                          )}
                          {cond.onsetDate && (
                            <Typography variant="body2" color="text.secondary">
                              Onset: {new Date(cond.onsetDate).toLocaleDateString()}
                            </Typography>
                          )}
                          {cond.recordedDate && (
                            <Typography variant="body2" color="text.secondary">
                              Recorded: {new Date(cond.recordedDate).toLocaleDateString()}
                            </Typography>
                          )}
                        </Box>
                      </Paper>
                    ))}
                  </Box>
                )}
              </CustomTabPanel>

              <CustomTabPanel value={tabValue} index={4}>
                {allergies.length === 0 ? (
                  <Typography color="text.secondary">No allergy information recorded</Typography>
                ) : (
                  <Box>
                    {allergies.map(allergy => (
                      <Paper key={allergy.id} sx={{ p: 2, mb: 2, bgcolor: 'grey.50' }} elevation={0}>
                        <Box sx={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', flexWrap: 'wrap', gap: 1 }}>
                          <Typography variant="subtitle1" sx={{ fontWeight: 600 }}>
                            {allergy.substanceDisplay || allergy.substanceCode || 'Unknown substance'}
                          </Typography>
                          <Box sx={{ display: 'flex', gap: 0.75 }}>
                            {allergy.criticality && (
                              <Chip
                                label={`Criticality: ${allergy.criticality}`}
                                size="small"
                                color={allergy.criticality.toLowerCase() === 'high' ? 'error' : 'warning'}
                                variant="outlined"
                              />
                            )}
                            {allergy.clinicalStatus && (
                              <Chip
                                label={allergy.clinicalStatus}
                                size="small"
                                variant="outlined"
                                sx={{ textTransform: 'capitalize' }}
                              />
                            )}
                          </Box>
                        </Box>
                        {allergy.reactionText && (
                          <Typography variant="body2" sx={{ mt: 1 }}>
                            Reaction: {allergy.reactionText}
                          </Typography>
                        )}
                        <Box sx={{ display: 'flex', flexWrap: 'wrap', gap: 2, mt: 0.75 }}>
                          {allergy.substanceCode && (
                            <Typography variant="body2" color="text.secondary">Code: {allergy.substanceCode}</Typography>
                          )}
                          {allergy.recordedDate && (
                            <Typography variant="body2" color="text.secondary">
                              Recorded: {new Date(allergy.recordedDate).toLocaleDateString()}
                            </Typography>
                          )}
                        </Box>
                      </Paper>
                    ))}
                  </Box>
                )}
              </CustomTabPanel>

              <CustomTabPanel value={tabValue} index={5}>
                {appointments.length === 0 ? (
                  <Typography color="text.secondary">No appointments recorded.</Typography>
                ) : (
                  <Box>
                    {appointments.map(appt => (
                      <Paper key={appt.id} sx={{ p: 2, mb: 2, bgcolor: 'grey.50' }} elevation={0}>
                        <Box sx={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
                          <Typography variant="subtitle1" sx={{ fontWeight: 600 }}>
                            {appt.description || 'Appointment'}
                          </Typography>
                          <Typography variant="body2" sx={{ color: 'primary.main', fontWeight: 500, textTransform: 'capitalize' }}>
                            {appt.status}
                          </Typography>
                        </Box>
                        <Typography variant="body2" color="text.secondary" sx={{ display: 'flex', alignItems: 'center', mt: 1 }}>
                          <Clock size={14} style={{ marginRight: 4 }} />
                          {appt.startTime ? new Date(appt.startTime).toLocaleString() : 'Time not scheduled'}
                          {appt.endTime ? ` — ${new Date(appt.endTime).toLocaleTimeString()}` : ''}
                        </Typography>
                      </Paper>
                    ))}
                  </Box>
                )}
              </CustomTabPanel>

              <CustomTabPanel value={tabValue} index={6}>
                <AiSummaryPanel patientId={patient.id} />
              </CustomTabPanel>
            </CardContent>
          </Card>
        </Grid>
      </Grid>
    </Box>
  );
};

export default PatientDetail;
