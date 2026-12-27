import React, { useState } from 'react';
import { useNavigate, useSearchParams } from 'react-router-dom';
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

const Login: React.FC = () => {
  const navigate = useNavigate();
  const [searchParams] = useSearchParams();
  const { setAuthenticatedSession } = useCurrentUser();

  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [error, setError] = useState('');
  const [loading, setLoading] = useState(false);

  const isIdleSignOut = searchParams.get('reason') === 'idle';

  const handleLogin = async (e: React.FormEvent) => {
    e.preventDefault();
    setError('');
    setLoading(true);
    try {
      const response = await api.post<AuthSessionResponse>('/api/auth/login', { email, password });
      if (response.data?.user) {
        setAuthenticatedSession(response.data.user, response.data.idleTimeoutMinutes);
      }
      navigate('/patients', { replace: true });
    } catch (err: any) {
      setError(err.response?.data?.message || 'Login failed. Please check your credentials.');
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
        <Card sx={{ maxWidth: 420, width: '100%', p: { xs: 1, sm: 2 } }}>
          <CardContent>
            <Box sx={{ display: 'flex', alignItems: 'center', justifyContent: 'center', mb: 2.5 }}>
              <Activity size={32} color="#005ea2" aria-hidden="true" />
              <Typography variant="h4" component="h1" sx={{ ml: 1, color: 'primary.main' }}>
                Insights
              </Typography>
            </Box>
            <Typography variant="body1" align="center" color="text.secondary" sx={{ mb: 3 }}>
              Sign in to access patient clinical data.
            </Typography>

            {isIdleSignOut && !error && (
              <Alert severity="info" role="status" data-testid="idle-logout-notice" sx={{ mb: 2.5 }}>
                You were signed out due to inactivity. Please sign in again.
              </Alert>
            )}

            {error && (
              <Alert severity="error" role="alert" sx={{ mb: 2.5 }}>
                {error}
              </Alert>
            )}

            <form onSubmit={handleLogin} noValidate>
              <TextField
                id="login-email"
                label="Email Address"
                type="email"
                autoComplete="email"
                fullWidth
                required
                variant="outlined"
                margin="normal"
                value={email}
                onChange={(e) => setEmail(e.target.value)}
                disabled={loading}
              />
              <TextField
                id="login-password"
                label="Password"
                type="password"
                autoComplete="current-password"
                fullWidth
                required
                variant="outlined"
                margin="normal"
                value={password}
                onChange={(e) => setPassword(e.target.value)}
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
                    <span>Signing in...</span>
                  </Box>
                ) : (
                  'Sign In'
                )}
              </Button>
              <Button
                type="button"
                variant="text"
                fullWidth
                onClick={() => navigate('/register')}
                disabled={loading}
              >
                Don&apos;t have an account? Sign up
              </Button>
            </form>
          </CardContent>
        </Card>
      </Box>
    </Box>
  );
};

export default Login;
