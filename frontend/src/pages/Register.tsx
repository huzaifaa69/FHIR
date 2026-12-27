import React, { useState } from 'react';
import { useNavigate } from 'react-router-dom';
import {
  Box,
  Card,
  CardContent,
  Typography,
  TextField,
  Button,
  Alert,
  CircularProgress,
} from '@mui/material';
import { Activity } from 'lucide-react';
import api from '../api/axios';
import DemoBanner from '../components/DemoBanner';
import { useCurrentUser } from '../context/UserContext';
import type { AuthSessionResponse } from '../types';

const Register: React.FC = () => {
  const navigate = useNavigate();
  const { setAuthenticatedSession } = useCurrentUser();
  const [formData, setFormData] = useState({
    email: '',
    password: '',
    firstName: '',
    lastName: '',
  });
  const [error, setError] = useState('');
  const [loading, setLoading] = useState(false);

  const handleChange = (e: React.ChangeEvent<HTMLInputElement>) => {
    setFormData({ ...formData, [e.target.name]: e.target.value });
  };

  const handleRegister = async (e: React.FormEvent) => {
    e.preventDefault();
    setError('');

    if (formData.password.length < 6) {
      setError('Password must be at least 6 characters.');
      return;
    }

    setLoading(true);
    try {
      const response = await api.post<AuthSessionResponse>('/api/auth/register', formData);
      if (response.data?.user) {
        setAuthenticatedSession(response.data.user, response.data.idleTimeoutMinutes);
      }
      navigate('/patients', { replace: true });
    } catch (err: any) {
      setError(err.response?.data?.message || 'Registration failed. Please try again.');
    } finally {
      setLoading(false);
    }
  };

  return (
    <Box sx={{ minHeight: '100vh', display: 'flex', flexDirection: 'column', bgcolor: 'background.default' }}>
      <DemoBanner />
      <Box
        component="main"
        sx={{
          flexGrow: 1,
          display: 'flex',
          alignItems: 'center',
          justifyContent: 'center',
          p: 2,
        }}
      >
        <Card sx={{ maxWidth: 460, width: '100%', p: { xs: 1, sm: 2 } }}>
          <CardContent>
            <Box sx={{ display: 'flex', alignItems: 'center', justifyContent: 'center', mb: 2.5 }}>
              <Activity size={32} color="#005ea2" aria-hidden="true" />
              <Typography variant="h4" component="h1" sx={{ ml: 1, color: 'primary.main' }}>
                Insights
              </Typography>
            </Box>
            <Typography variant="body1" align="center" color="text.secondary" sx={{ mb: 3 }}>
              Create an account. New accounts start with limited access until an administrator assigns a role.
            </Typography>

            {error && (
              <Alert severity="error" role="alert" sx={{ mb: 2.5 }}>
                {error}
              </Alert>
            )}

            <form onSubmit={handleRegister}>
              <Box sx={{ display: 'flex', flexDirection: { xs: 'column', sm: 'row' }, gap: 2, mb: 1 }}>
                <TextField
                  id="register-first-name"
                  label="First Name"
                  name="firstName"
                  autoComplete="given-name"
                  fullWidth
                  required
                  variant="outlined"
                  value={formData.firstName}
                  onChange={handleChange}
                  disabled={loading}
                />
                <TextField
                  id="register-last-name"
                  label="Last Name"
                  name="lastName"
                  autoComplete="family-name"
                  fullWidth
                  required
                  variant="outlined"
                  value={formData.lastName}
                  onChange={handleChange}
                  disabled={loading}
                />
              </Box>
              <TextField
                id="register-email"
                label="Email Address"
                name="email"
                type="email"
                autoComplete="email"
                fullWidth
                required
                variant="outlined"
                margin="normal"
                value={formData.email}
                onChange={handleChange}
                disabled={loading}
              />
              <TextField
                id="register-password"
                label="Password"
                name="password"
                type="password"
                autoComplete="new-password"
                fullWidth
                required
                variant="outlined"
                margin="normal"
                value={formData.password}
                onChange={handleChange}
                disabled={loading}
                sx={{ mb: 3 }}
              />
              <Button
                type="submit"
                variant="contained"
                color="primary"
                fullWidth
                size="large"
                disabled={loading}
                sx={{ mb: 1.5 }}
              >
                {loading ? (
                  <Box sx={{ display: 'flex', alignItems: 'center', gap: 1 }}>
                    <CircularProgress size={20} color="inherit" />
                    <span>Creating account...</span>
                  </Box>
                ) : (
                  'Register'
                )}
              </Button>
              <Button
                type="button"
                variant="text"
                fullWidth
                onClick={() => navigate('/login')}
                disabled={loading}
              >
                Already have an account? Sign in
              </Button>
            </form>
          </CardContent>
        </Card>
      </Box>
    </Box>
  );
};

export default Register;
