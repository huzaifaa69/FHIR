import React, { useEffect, useState } from 'react';
import { Box, Typography } from '@mui/material';
import { AlertTriangle } from 'lucide-react';
import api from '../api/axios';
import type { ActuatorInfoResponse } from '../types';

let cachedDemoMode: boolean | null = null;
let inflightRequest: Promise<boolean> | null = null;

export function resetDemoInfoCache(): void {
  cachedDemoMode = null;
  inflightRequest = null;
}

async function fetchDemoMode(): Promise<boolean> {
  if (cachedDemoMode !== null) {
    return cachedDemoMode;
  }
  if (!inflightRequest) {
    inflightRequest = Promise.resolve(api.get<ActuatorInfoResponse>('/actuator/info'))
      .then((res) => {
        const env = res?.data?.environment;
        const profiles = env?.profiles ?? [];
        const isProd = profiles.some((p) => p.toLowerCase() === 'prod');
        const isDemo = !isProd && Boolean(env?.demoMode);
        cachedDemoMode = isDemo;
        return isDemo;
      })
      .catch(() => {
        cachedDemoMode = false;
        return false;
      })
      .finally(() => {
        inflightRequest = null;
      });
  }
  return inflightRequest;
}

const DemoBanner: React.FC = () => {
  const [showDemo, setShowDemo] = useState<boolean>(() => cachedDemoMode === true);

  useEffect(() => {
    let active = true;
    fetchDemoMode().then((isDemo) => {
      if (active) {
        setShowDemo(isDemo);
      }
    });
    return () => {
      active = false;
    };
  }, []);

  if (!showDemo) {
    return null;
  }

  return (
    <Box
      role="status"
      aria-live="polite"
      data-testid="demo-banner"
      sx={{
        width: '100%',
        bgcolor: '#fff4e5',
        color: '#663c00',
        borderBottom: '1px solid #f59e0b',
        px: 2,
        py: 0.75,
        display: 'flex',
        alignItems: 'center',
        justifyContent: 'center',
        gap: 1,
        textAlign: 'center',
        zIndex: (theme) => theme.zIndex.appBar + 2,
      }}
    >
      <AlertTriangle size={16} aria-hidden="true" style={{ flexShrink: 0 }} />
      <Typography variant="body2" sx={{ fontWeight: 600, fontSize: { xs: '0.78rem', sm: '0.84rem' } }}>
        Demo with synthetic patients - not real patient data
      </Typography>
    </Box>
  );
};

export default DemoBanner;
