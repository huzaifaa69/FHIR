import React, { useCallback, useEffect, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import {
  Alert,
  Box,
  Button,
  Chip,
  CircularProgress,
  Dialog,
  DialogActions,
  DialogContent,
  DialogTitle,
  FormControl,
  IconButton,
  InputAdornment,
  InputLabel,
  MenuItem,
  Paper,
  Select,
  Table,
  TableBody,
  TableCell,
  TableContainer,
  TableHead,
  TablePagination,
  TableRow,
  TableSortLabel,
  TextField,
  Tooltip,
  Typography,
} from '@mui/material';
import {
  Search,
  ExternalLink,
  RefreshCw,
  X,
  ShieldAlert,
  UserPlus,
  Lock,
} from 'lucide-react';
import api from '../api/axios';
import { useCurrentUser } from '../context/UserContext';
import type { Patient, PagedResponse, User } from '../types';
import { calculateAgeYears, capitalizeWord, formatShortDate } from '../utils/clinicalFormat';

type SortField = 'lastName' | 'fhirId' | 'birthDate';
type SortDirection = 'asc' | 'desc';

const PatientList: React.FC = () => {
  const navigate = useNavigate();
  const { user } = useCurrentUser();

  const [patients, setPatients] = useState<Patient[]>([]);
  const [loading, setLoading] = useState(true);
  const [errorStatus, setErrorStatus] = useState<number | null>(null);
  const [errorMessage, setErrorMessage] = useState<string | null>(null);

  const [searchInput, setSearchInput] = useState('');
  const [appliedSearch, setAppliedSearch] = useState('');
  const [sortBy, setSortBy] = useState<SortField>('lastName');
  const [sortDir, setSortDir] = useState<SortDirection>('asc');
  const [page, setPage] = useState(0);
  const [rowsPerPage, setRowsPerPage] = useState(15);
  const [totalElements, setTotalElements] = useState(0);

  const [syncingId, setSyncingId] = useState<string | null>(null);
  const [syncingMaster, setSyncingMaster] = useState(false);
  const [statusBanner, setStatusBanner] = useState<{ severity: 'success' | 'info' | 'error'; text: string } | null>(null);

  // Admin patient assignment dialog state
  const [assignPatientTarget, setAssignPatientTarget] = useState<Patient | null>(null);
  const [allUsers, setAllUsers] = useState<User[]>([]);
  const [loadingUsers, setLoadingUsers] = useState(false);
  const [selectedUserId, setSelectedUserId] = useState('');
  const [assignSubmitting, setAssignSubmitting] = useState(false);
  const [assignError, setAssignError] = useState<string | null>(null);

  const isAdmin = Boolean(user?.roles?.includes('ADMIN'));
  const showMasterSync = user === null || isAdmin;

  // Debounce search input to avoid flooding the backend while typing
  useEffect(() => {
    const timer = window.setTimeout(() => {
      const trimmed = searchInput.trim();
      setAppliedSearch((prev) => {
        if (prev !== trimmed) {
          setPage(0);
        }
        return trimmed;
      });
    }, 200);
    return () => window.clearTimeout(timer);
  }, [searchInput]);

  const fetchPatients = useCallback(
    async (pageIndex: number, size: number, searchTerm: string, field: SortField, dir: SortDirection) => {
      setLoading(true);
      setErrorStatus(null);
      setErrorMessage(null);
      try {
        const params = new URLSearchParams({
          page: String(pageIndex),
          size: String(size),
          sort: `${field},${dir}`,
        });
        if (searchTerm) {
          params.set('search', searchTerm);
        }
        const response = await api.get<PagedResponse<Patient>>(`/api/patients?${params.toString()}`);
        setPatients(response.data?.content ?? []);
        setTotalElements(response.data?.totalElements ?? 0);
      } catch (err: any) {
        const status = err?.response?.status ?? null;
        setErrorStatus(status);
        if (status === 403) {
          setErrorMessage(
            'Your account does not have clinical access permissions yet. Ask an administrator to assign a clinical role and patients.'
          );
        } else {
          setErrorMessage(
            err?.response?.data?.message || 'Unable to load the patient list right now. Please try again.'
          );
        }
        setPatients([]);
        setTotalElements(0);
      } finally {
        setLoading(false);
      }
    },
    []
  );

  useEffect(() => {
    fetchPatients(page, rowsPerPage, appliedSearch, sortBy, sortDir);
  }, [page, rowsPerPage, appliedSearch, sortBy, sortDir, fetchPatients]);

  const handleSort = (field: SortField) => {
    if (sortBy === field) {
      setSortDir((prev) => (prev === 'asc' ? 'desc' : 'asc'));
    } else {
      setSortBy(field);
      setSortDir('asc');
    }
    setPage(0);
  };

  const handleChangePage = (_: unknown, newPage: number) => {
    setPage(newPage);
  };

  const handleChangeRowsPerPage = (event: React.ChangeEvent<HTMLInputElement>) => {
    setRowsPerPage(parseInt(event.target.value, 10));
    setPage(0);
  };

  const handleSyncPatient = async (e: React.MouseEvent, patient: Patient) => {
    e.stopPropagation();
    setSyncingId(patient.fhirId);
    setStatusBanner(null);
    try {
      await api.post(`/api/patients/fhir/${patient.fhirId}/sync`);
      setStatusBanner({
        severity: 'success',
        text: `Synced ${patient.lastName}, ${patient.firstName} from FHIR.`,
      });
      await fetchPatients(page, rowsPerPage, appliedSearch, sortBy, sortDir);
    } catch (err: any) {
      setStatusBanner({
        severity: 'error',
        text: err?.response?.data?.message || 'Failed to sync patient from FHIR. Please try again.',
      });
    } finally {
      setSyncingId(null);
    }
  };

  const handleSyncMasterIndex = async () => {
    setSyncingMaster(true);
    setStatusBanner(null);
    try {
      const response = await api.post('/api/patients/sync');
      const syncedCount = response.data.synced;
      if (syncedCount > 0) {
        setStatusBanner({
          severity: 'success',
          text: `Successfully synced ${syncedCount} patients.`,
        });
      } else {
        setStatusBanner({
          severity: 'info',
          text: 'No new patients found to sync.',
        });
      }
      await fetchPatients(page, rowsPerPage, appliedSearch, sortBy, sortDir);
    } catch (err: any) {
      const status = err?.response?.status;
      setStatusBanner({
        severity: 'error',
        text:
          status === 403
            ? 'Only administrators can sync the master patient index.'
            : 'Failed to sync master patient index. Please try again.',
      });
    } finally {
      setSyncingMaster(false);
    }
  };

  const handleOpenAssignDialog = async (e: React.MouseEvent, patient: Patient) => {
    e.stopPropagation();
    setAssignPatientTarget(patient);
    setAssignError(null);
    setSelectedUserId('');
    if (allUsers.length === 0) {
      setLoadingUsers(true);
      try {
        const res = await api.get<User[]>('/api/admin/users');
        setAllUsers(res.data ?? []);
      } catch (err: any) {
        setAssignError(err?.response?.data?.message || 'Unable to load users for assignment.');
      } finally {
        setLoadingUsers(false);
      }
    }
  };

  const handleAssignSubmit = async () => {
    if (!assignPatientTarget || !selectedUserId) return;
    setAssignSubmitting(true);
    setAssignError(null);
    try {
      await api.post(`/api/admin/users/${selectedUserId}/patients/${assignPatientTarget.id}`);
      const assignedUser = allUsers.find((u) => u.id === selectedUserId);
      setStatusBanner({
        severity: 'success',
        text: `Assigned ${assignPatientTarget.lastName}, ${assignPatientTarget.firstName} to ${assignedUser?.email ?? 'selected user'}.`,
      });
      setAssignPatientTarget(null);
    } catch (err: any) {
      setAssignError(err?.response?.data?.message || 'Failed to assign patient. Please try again.');
    } finally {
      setAssignSubmitting(false);
    }
  };

  const renderAllergyCell = (patient: Patient) => {
    const count = patient.allergyCount ?? 0;
    const highCount = patient.highCriticalityAllergyCount ?? 0;

    if (count === 0) {
      return (
        <Chip
          label="0 recorded"
          size="small"
          variant="outlined"
          color="default"
          sx={{ fontSize: '0.75rem' }}
        />
      );
    }

    const label = count === 1 ? '1 allergy' : `${count} allergies`;
    const chip = (
      <Chip
        icon={<ShieldAlert size={14} aria-hidden="true" />}
        label={highCount > 0 ? `${label} (high)` : label}
        size="small"
        color={highCount > 0 ? 'error' : 'warning'}
        variant={highCount > 0 ? 'filled' : 'outlined'}
        sx={{ fontWeight: 600, fontSize: '0.75rem' }}
      />
    );

    return highCount > 0 ? (
      <Tooltip title={`${highCount} high-criticality ${highCount === 1 ? 'allergy' : 'allergies'} recorded`}>
        {chip}
      </Tooltip>
    ) : (
      chip
    );
  };

  if (errorStatus === 403) {
    return (
      <Box>
        <Typography variant="h3" component="h1" sx={{ color: '#1a1a1a', mb: 3 }}>
          Patients
        </Typography>
        <Alert
          severity="warning"
          icon={<Lock size={20} aria-hidden="true" />}
          data-testid="clinical-access-restricted"
          sx={{ p: 2 }}
        >
          <Typography variant="subtitle1" sx={{ fontWeight: 700, mb: 0.5 }}>
            Clinical Access Restricted
          </Typography>
          <Typography variant="body2">{errorMessage}</Typography>
        </Alert>
      </Box>
    );
  }

  return (
    <Box>
      <Box
        sx={{
          display: 'flex',
          justifyContent: 'space-between',
          alignItems: { xs: 'flex-start', sm: 'center' },
          flexDirection: { xs: 'column', sm: 'row' },
          gap: 2,
          mb: 3,
        }}
      >
        <Box>
          <Typography variant="h3" component="h1" sx={{ color: '#1a1a1a' }}>
            Patients
          </Typography>
          <Typography variant="body2" color="text.secondary">
            Select a patient to view clinical records, trends, and grounded AI summaries.
          </Typography>
        </Box>
        {showMasterSync && (
          <Button
            variant="contained"
            color="primary"
            startIcon={syncingMaster ? <CircularProgress size={18} color="inherit" /> : <RefreshCw size={18} aria-hidden="true" />}
            onClick={handleSyncMasterIndex}
            disabled={syncingMaster}
          >
            {syncingMaster ? 'Syncing...' : 'Sync Master Patient Index'}
          </Button>
        )}
      </Box>

      {statusBanner && (
        <Alert
          severity={statusBanner.severity}
          onClose={() => setStatusBanner(null)}
          sx={{ mb: 2.5 }}
        >
          {statusBanner.text}
        </Alert>
      )}

      {errorMessage && (
        <Alert
          severity="error"
          sx={{ mb: 2.5 }}
          action={
            <Button
              color="inherit"
              size="small"
              onClick={() => fetchPatients(page, rowsPerPage, appliedSearch, sortBy, sortDir)}
            >
              Retry
            </Button>
          }
        >
          {errorMessage}
        </Alert>
      )}

      <Paper sx={{ mb: 3, p: 2 }}>
        <TextField
          id="patient-search-input"
          label="Search patients by name or patient ID"
          placeholder="Search by patient name or ID (e.g., Kulkarni, Kavitha, opd-patient-1)..."
          fullWidth
          variant="outlined"
          size="small"
          value={searchInput}
          onChange={(e) => setSearchInput(e.target.value)}
          slotProps={{
            input: {
              startAdornment: (
                <InputAdornment position="start">
                  <Search size={18} color="#6b7280" aria-hidden="true" />
                </InputAdornment>
              ),
              endAdornment: searchInput ? (
                <InputAdornment position="end">
                  <IconButton
                    size="small"
                    aria-label="Clear search"
                    onClick={() => {
                      setSearchInput('');
                      setAppliedSearch('');
                      setPage(0);
                    }}
                  >
                    <X size={16} aria-hidden="true" />
                  </IconButton>
                </InputAdornment>
              ) : undefined,
            },
          }}
        />
      </Paper>

      <TableContainer component={Paper} elevation={0} sx={{ overflowX: 'auto', border: '1px solid #e5e7eb' }}>
        <Table sx={{ minWidth: 720 }} aria-label="Patients table">
          <TableHead>
            <TableRow>
              <TableCell sortDirection={sortBy === 'fhirId' ? sortDir : false}>
                <TableSortLabel
                  active={sortBy === 'fhirId'}
                  direction={sortBy === 'fhirId' ? sortDir : 'asc'}
                  onClick={() => handleSort('fhirId')}
                >
                  Patient ID
                </TableSortLabel>
              </TableCell>
              <TableCell sortDirection={sortBy === 'lastName' ? sortDir : false}>
                <TableSortLabel
                  active={sortBy === 'lastName'}
                  direction={sortBy === 'lastName' ? sortDir : 'asc'}
                  onClick={() => handleSort('lastName')}
                >
                  Name
                </TableSortLabel>
              </TableCell>
              <TableCell sortDirection={sortBy === 'birthDate' ? sortDir : false}>
                <TableSortLabel
                  active={sortBy === 'birthDate'}
                  direction={sortBy === 'birthDate' ? sortDir : 'asc'}
                  onClick={() => handleSort('birthDate')}
                >
                  Age / Sex
                </TableSortLabel>
              </TableCell>
              <TableCell>Allergies</TableCell>
              <TableCell>Last Visit</TableCell>
              <TableCell align="right">Actions</TableCell>
            </TableRow>
          </TableHead>
          <TableBody>
            {loading ? (
              <TableRow>
                <TableCell colSpan={6} align="center" sx={{ py: 6 }}>
                  <Box role="status" sx={{ display: 'flex', flexDirection: 'column', alignItems: 'center', gap: 1.5 }}>
                    <CircularProgress size={28} />
                    <Typography variant="body2" color="text.secondary">
                      Loading patients...
                    </Typography>
                  </Box>
                </TableCell>
              </TableRow>
            ) : patients.length === 0 ? (
              <TableRow>
                <TableCell colSpan={6} align="center" sx={{ py: 6, color: 'text.secondary' }}>
                  {appliedSearch ? (
                    <Box sx={{ display: 'flex', flexDirection: 'column', alignItems: 'center', gap: 1.5 }}>
                      <Typography variant="body1">
                        No patients match &ldquo;{appliedSearch}&rdquo;.
                      </Typography>
                      <Button
                        size="small"
                        variant="outlined"
                        onClick={() => {
                          setSearchInput('');
                          setAppliedSearch('');
                          setPage(0);
                        }}
                      >
                        Clear Search
                      </Button>
                    </Box>
                  ) : (
                    <Typography variant="body1">No patients found.</Typography>
                  )}
                </TableCell>
              </TableRow>
            ) : (
              patients.map((patient) => {
                const age = calculateAgeYears(patient.birthDate);
                const fullName = `${patient.lastName}, ${patient.firstName}`;
                return (
                  <TableRow
                    key={patient.id}
                    hover
                    tabIndex={0}
                    aria-label={`Open chart for ${fullName}`}
                    onClick={() => navigate(`/patients/${patient.id}`)}
                    onKeyDown={(e) => {
                      if (e.key === 'Enter' || e.key === ' ') {
                        e.preventDefault();
                        navigate(`/patients/${patient.id}`);
                      }
                    }}
                    sx={{
                      cursor: 'pointer',
                      '&:last-child td, &:last-child th': { border: 0 },
                    }}
                  >
                    <TableCell component="th" scope="row">
                      <Typography variant="body2" sx={{ fontFamily: 'monospace', color: 'text.secondary' }}>
                        {patient.fhirId}
                      </Typography>
                    </TableCell>
                    <TableCell sx={{ fontWeight: 600 }}>
                      {fullName}
                    </TableCell>
                    <TableCell>
                      <Typography variant="body2" sx={{ fontWeight: 500 }}>
                        {age !== null ? `${age} yrs` : 'Age N/A'} · {capitalizeWord(patient.gender)}
                      </Typography>
                      <Typography variant="caption" color="text.secondary">
                        DOB: {patient.birthDate || 'Unknown'}
                      </Typography>
                    </TableCell>
                    <TableCell>{renderAllergyCell(patient)}</TableCell>
                    <TableCell>
                      <Typography variant="body2" color={patient.lastVisitDate ? 'text.primary' : 'text.secondary'}>
                        {patient.lastVisitDate ? formatShortDate(patient.lastVisitDate) : 'No visits'}
                      </Typography>
                    </TableCell>
                    <TableCell align="right" sx={{ whiteSpace: 'nowrap' }}>
                      {isAdmin && (
                        <Tooltip title="Assign patient to a clinician or staff user">
                          <IconButton
                            size="small"
                            color="primary"
                            aria-label={`Assign ${fullName} to user`}
                            onClick={(e) => handleOpenAssignDialog(e, patient)}
                          >
                            <UserPlus size={18} aria-hidden="true" />
                          </IconButton>
                        </Tooltip>
                      )}
                      <Tooltip title="Sync patient from FHIR">
                        <IconButton
                          size="small"
                          color="primary"
                          aria-label={`Sync ${fullName} from FHIR`}
                          onClick={(e) => handleSyncPatient(e, patient)}
                          disabled={syncingId === patient.fhirId}
                        >
                          {syncingId === patient.fhirId ? (
                            <CircularProgress size={16} />
                          ) : (
                            <RefreshCw size={18} aria-hidden="true" />
                          )}
                        </IconButton>
                      </Tooltip>
                      <Tooltip title="Open patient chart">
                        <IconButton
                          size="small"
                          color="secondary"
                          aria-label={`View details for ${fullName}`}
                          onClick={(e) => {
                            e.stopPropagation();
                            navigate(`/patients/${patient.id}`);
                          }}
                        >
                          <ExternalLink size={18} aria-hidden="true" />
                        </IconButton>
                      </Tooltip>
                    </TableCell>
                  </TableRow>
                );
              })
            )}
          </TableBody>
        </Table>
        <TablePagination
          rowsPerPageOptions={[10, 15, 25]}
          component="div"
          count={totalElements}
          rowsPerPage={rowsPerPage}
          page={page}
          onPageChange={handleChangePage}
          onRowsPerPageChange={handleChangeRowsPerPage}
        />
      </TableContainer>

      {/* Admin-only Patient Assignment Dialog */}
      <Dialog
        open={Boolean(assignPatientTarget)}
        onClose={() => !assignSubmitting && setAssignPatientTarget(null)}
        fullWidth
        maxWidth="xs"
        aria-labelledby="assign-patient-dialog-title"
      >
        <DialogTitle id="assign-patient-dialog-title">
          Assign Patient Access
        </DialogTitle>
        <DialogContent>
          {assignPatientTarget && (
            <Typography variant="body2" color="text.secondary" sx={{ mb: 2 }}>
              Grant access to <strong>{assignPatientTarget.lastName}, {assignPatientTarget.firstName}</strong> ({assignPatientTarget.fhirId})
            </Typography>
          )}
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
              <InputLabel id="assign-user-select-label">Select User</InputLabel>
              <Select
                labelId="assign-user-select-label"
                id="assign-user-select"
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
          <Button onClick={() => setAssignPatientTarget(null)} disabled={assignSubmitting}>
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
    </Box>
  );
};

export default PatientList;
