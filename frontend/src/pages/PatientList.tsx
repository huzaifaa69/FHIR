import React, { useEffect, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { 
  Box, 
  Typography, 
  Paper, 
  Table, 
  TableBody, 
  TableCell, 
  TableContainer, 
  TableHead, 
  TableRow,
  TablePagination,
  Chip,
  IconButton,
  Button,
  CircularProgress,
  TextField,
  InputAdornment
} from '@mui/material';
import { Search, ExternalLink, RefreshCw } from 'lucide-react';
import api from '../api/axios';
import type { Patient, PagedResponse } from '../types';

const PatientList: React.FC = () => {
  const navigate = useNavigate();
  const [patients, setPatients] = useState<Patient[]>([]);
  const [loading, setLoading] = useState(true);
  const [page, setPage] = useState(0);
  const [rowsPerPage, setRowsPerPage] = useState(10);
  const [totalElements, setTotalElements] = useState(0);
  const [syncingId, setSyncingId] = useState<string | null>(null);
  const [syncingMaster, setSyncingMaster] = useState(false);
  const [syncMessage, setSyncMessage] = useState<string | null>(null);

  const fetchPatients = async (pageIndex: number, size: number) => {
    setLoading(true);
    try {
      const response = await api.get<PagedResponse<Patient>>(`/api/patients?page=${pageIndex}&size=${size}`);
      setPatients(response.data.content);
      setTotalElements(response.data.totalElements);
    } catch (error) {
      console.error('Failed to fetch patients', error);
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    fetchPatients(page, rowsPerPage);
  }, [page, rowsPerPage]);

  const handleChangePage = (_: unknown, newPage: number) => {
    setPage(newPage);
  };

  const handleChangeRowsPerPage = (event: React.ChangeEvent<HTMLInputElement>) => {
    setRowsPerPage(parseInt(event.target.value, 10));
    setPage(0);
  };

  const handleSyncPatient = async (e: React.MouseEvent, fhirId: string) => {
    e.stopPropagation();
    setSyncingId(fhirId);
    try {
      await api.post(`/api/patients/fhir/${fhirId}/sync`);
      fetchPatients(page, rowsPerPage);
    } catch (error) {
      console.error('Failed to sync patient', error);
    } finally {
      setSyncingId(null);
    }
  };

  const handleSyncMasterIndex = async () => {
    setSyncingMaster(true);
    setSyncMessage(null);
    try {
      const response = await api.post('/api/patients/sync');
      const syncedCount = response.data.synced;
      if (syncedCount > 0) {
        setSyncMessage(`Successfully synced ${syncedCount} patients.`);
      } else {
        setSyncMessage('No new patients found to sync.');
      }
      fetchPatients(page, rowsPerPage);
    } catch (error) {
      console.error('Failed to sync master patient index', error);
      setSyncMessage('Failed to sync master patient index. Please try again.');
    } finally {
      setSyncingMaster(false);
      // Auto-hide message after 5 seconds
      setTimeout(() => setSyncMessage(null), 5000);
    }
  };

  return (
    <Box>
      <Box sx={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', mb: 3 }}>
        <Typography variant="h3" sx={{ color: '#1a1a1a' }}>Patients</Typography>
        <Button 
          variant="contained" 
          color="primary" 
          startIcon={syncingMaster ? <CircularProgress size={18} color="inherit" /> : <RefreshCw size={18} />}
          onClick={handleSyncMasterIndex}
          disabled={syncingMaster}
        >
          {syncingMaster ? 'Syncing...' : 'Sync Master Patient Index'}
        </Button>
      </Box>

      {syncMessage && (
        <Box sx={{ mb: 3, p: 2, bgcolor: syncMessage.includes('Failed') ? '#fdecea' : '#e8f5e9', color: syncMessage.includes('Failed') ? '#d32f2f' : '#2e7d32', borderRadius: 1 }}>
          <Typography variant="body2">{syncMessage}</Typography>
        </Box>
      )}

      <Paper sx={{ mb: 3, p: 2 }}>
        <TextField
          fullWidth
          placeholder="Search patients by name, MRN, or DOB..."
          variant="outlined"
          size="small"
          slotProps={{
            input: {
              startAdornment: (
                <InputAdornment position="start">
                  <Search size={20} color="#9e9e9e" />
                </InputAdornment>
              ),
            }
          }}
        />
      </Paper>

      <TableContainer component={Paper} elevation={0}>
        <Table sx={{ minWidth: 650 }}>
          <TableHead>
            <TableRow>
              <TableCell>Patient ID (FHIR)</TableCell>
              <TableCell>Name</TableCell>
              <TableCell>DOB</TableCell>
              <TableCell>Gender</TableCell>
              <TableCell>Status</TableCell>
              <TableCell align="right">Actions</TableCell>
            </TableRow>
          </TableHead>
          <TableBody>
            {loading ? (
              <TableRow>
                <TableCell colSpan={6} align="center" sx={{ py: 5 }}>
                  <CircularProgress />
                </TableCell>
              </TableRow>
            ) : patients.length === 0 ? (
              <TableRow>
                <TableCell colSpan={6} align="center" sx={{ py: 5, color: 'text.secondary' }}>
                  No patients found.
                </TableCell>
              </TableRow>
            ) : (
              patients.map((patient) => (
                <TableRow
                  key={patient.id}
                  hover
                  sx={{ cursor: 'pointer', '&:last-child td, &:last-child th': { border: 0 } }}
                  onClick={() => navigate(`/patients/${patient.id}`)}
                >
                  <TableCell component="th" scope="row">
                    <Typography variant="body2" sx={{ fontFamily: 'monospace', color: 'text.secondary' }}>
                      {patient.fhirId}
                    </Typography>
                  </TableCell>
                  <TableCell sx={{ fontWeight: 500 }}>
                    {patient.lastName}, {patient.firstName}
                  </TableCell>
                  <TableCell>{patient.birthDate}</TableCell>
                  <TableCell sx={{ textTransform: 'capitalize' }}>{patient.gender}</TableCell>
                  <TableCell>
                    <Chip 
                      label={patient.active ? 'Active' : 'Inactive'} 
                      color={patient.active ? 'success' : 'default'} 
                      size="small" 
                    />
                  </TableCell>
                  <TableCell align="right">
                    <IconButton 
                      size="small" 
                      color="primary" 
                      onClick={(e) => handleSyncPatient(e, patient.fhirId)}
                      disabled={syncingId === patient.fhirId}
                      title="Sync from EHR"
                    >
                      {syncingId === patient.fhirId ? <CircularProgress size={18} /> : <RefreshCw size={18} />}
                    </IconButton>
                    <IconButton size="small" color="secondary" title="View Details">
                      <ExternalLink size={18} />
                    </IconButton>
                  </TableCell>
                </TableRow>
              ))
            )}
          </TableBody>
        </Table>
        <TablePagination
          rowsPerPageOptions={[5, 10, 25]}
          component="div"
          count={totalElements}
          rowsPerPage={rowsPerPage}
          page={page}
          onPageChange={handleChangePage}
          onRowsPerPageChange={handleChangeRowsPerPage}
        />
      </TableContainer>
    </Box>
  );
};

export default PatientList;
