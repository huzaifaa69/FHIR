import React, { useState } from 'react';
import { Outlet, useNavigate, useLocation } from 'react-router-dom';
import {
  Box,
  Drawer,
  AppBar,
  Toolbar,
  Typography,
  List,
  ListItem,
  ListItemButton,
  ListItemIcon,
  ListItemText,
  Avatar,
  Chip,
  IconButton,
} from '@mui/material';
import { Users, LogOut, Activity, Menu } from 'lucide-react';
import DemoBanner from '../components/DemoBanner';
import { useCurrentUser } from '../context/UserContext';
import { useIdleLogout } from '../hooks/useIdleLogout';

const DRAWER_WIDTH = 240;

const DashboardLayout: React.FC = () => {
  const navigate = useNavigate();
  const location = useLocation();
  const { user, idleTimeoutMinutes, logout } = useCurrentUser();
  const [mobileOpen, setMobileOpen] = useState(false);

  const handleLogout = async () => {
    await logout();
    navigate('/login', { replace: true });
  };

  useIdleLogout({
    enabled: Boolean(user),
    timeoutMinutes: idleTimeoutMinutes,
    onIdle: async () => {
      await logout();
      navigate('/login?reason=idle', { replace: true });
    },
  });

  const navItems = [
    { text: 'Patients', icon: <Users size={20} aria-hidden="true" />, path: '/patients' },
  ];

  const displayName = user
    ? `${user.firstName} ${user.lastName}`.trim() || user.email
    : 'Signed-in User';
  const primaryRole = user?.roles?.[0] ?? null;
  const initials = user
    ? `${user.firstName?.[0] ?? ''}${user.lastName?.[0] ?? ''}`.toUpperCase() || user.email[0].toUpperCase()
    : 'U';

  const drawerContent = (
    <Box sx={{ display: 'flex', flexDirection: 'column', height: '100%' }}>
      <Box sx={{ overflow: 'auto', pt: 2, flexGrow: 1 }}>
        <List aria-label="Primary navigation">
          {navItems.map((item) => (
            <ListItem key={item.text} disablePadding sx={{ mb: 0.5, px: 2 }}>
              <ListItemButton
                selected={location.pathname.startsWith(item.path)}
                onClick={() => {
                  navigate(item.path);
                  setMobileOpen(false);
                }}
                sx={{
                  borderRadius: 1,
                  '&.Mui-selected': {
                    bgcolor: 'primary.light',
                    color: 'primary.contrastText',
                    '& .MuiListItemIcon-root': {
                      color: 'primary.contrastText',
                    },
                    '&:hover': {
                      bgcolor: 'primary.main',
                    },
                  },
                }}
              >
                <ListItemIcon sx={{ minWidth: 40, color: 'text.secondary' }}>
                  {item.icon}
                </ListItemIcon>
                <ListItemText primary={<Typography sx={{ fontWeight: 500 }}>{item.text}</Typography>} />
              </ListItemButton>
            </ListItem>
          ))}
        </List>
      </Box>
      <Box sx={{ p: 2, borderTop: '1px solid #e5e7eb' }}>
        <ListItem disablePadding>
          <ListItemButton
            onClick={handleLogout}
            aria-label="Sign Out"
            sx={{ borderRadius: 1 }}
          >
            <ListItemIcon sx={{ minWidth: 40, color: 'error.main' }}>
              <LogOut size={20} aria-hidden="true" />
            </ListItemIcon>
            <ListItemText primary={<Typography sx={{ color: 'error.main', fontWeight: 500 }}>Sign Out</Typography>} />
          </ListItemButton>
        </ListItem>
      </Box>
    </Box>
  );

  return (
    <Box sx={{ display: 'flex', flexDirection: 'column', minHeight: '100vh', bgcolor: 'background.default' }}>
      <Box sx={{ position: 'sticky', top: 0, zIndex: (theme) => theme.zIndex.appBar + 1 }}>
        <DemoBanner />
        <AppBar
          position="static"
          sx={{
            bgcolor: '#ffffff',
            color: 'text.primary',
            boxShadow: '0 1px 3px 0 rgb(0 0 0 / 0.1), 0 1px 2px -1px rgb(0 0 0 / 0.1)',
          }}
        >
          <Toolbar sx={{ gap: 1 }}>
            <IconButton
              color="inherit"
              edge="start"
              onClick={() => setMobileOpen((prev) => !prev)}
              aria-label="Open navigation menu"
              sx={{ display: { md: 'none' }, mr: 0.5 }}
            >
              <Menu size={22} aria-hidden="true" />
            </IconButton>

            <Box
              component="button"
              type="button"
              onClick={() => navigate('/patients')}
              aria-label="Go to Patient Insights home"
              sx={{
                display: 'flex',
                alignItems: 'center',
                background: 'none',
                border: 'none',
                padding: 0.5,
                borderRadius: 1,
                cursor: 'pointer',
              }}
            >
              <Activity size={26} color="#005ea2" aria-hidden="true" />
              <Typography
                variant="h6"
                noWrap
                component="span"
                sx={{ ml: 1, fontWeight: 700, color: '#005ea2', fontSize: { xs: '1rem', sm: '1.125rem' } }}
              >
                Patient Insights
              </Typography>
            </Box>

            <Box sx={{ flexGrow: 1 }} />

            <Box sx={{ display: 'flex', alignItems: 'center', gap: 1.25 }}>
              {primaryRole && (
                <Chip
                  label={primaryRole}
                  size="small"
                  color={primaryRole === 'ADMIN' ? 'primary' : primaryRole === 'USER' ? 'default' : 'secondary'}
                  variant="outlined"
                  sx={{ fontWeight: 600, fontSize: '0.7rem' }}
                />
              )}
              <Typography
                variant="body2"
                sx={{ fontWeight: 500, display: { xs: 'none', sm: 'block' } }}
              >
                {displayName}
              </Typography>
              <Avatar
                sx={{ width: 32, height: 32, bgcolor: 'primary.main', fontSize: '0.8rem' }}
                aria-label={`User ${displayName}`}
              >
                {initials}
              </Avatar>
            </Box>
          </Toolbar>
        </AppBar>
      </Box>

      <Box sx={{ display: 'flex', flexGrow: 1, minHeight: 0 }}>
        {/* Mobile Drawer */}
        <Drawer
          variant="temporary"
          open={mobileOpen}
          onClose={() => setMobileOpen(false)}
          ModalProps={{ keepMounted: true }}
          sx={{
            display: { xs: 'block', md: 'none' },
            '& .MuiDrawer-paper': {
              width: DRAWER_WIDTH,
              boxSizing: 'border-box',
              bgcolor: '#f8fafc',
            },
          }}
        >
          {drawerContent}
        </Drawer>

        {/* Desktop Sidebar */}
        <Box
          component="nav"
          aria-label="Sidebar navigation"
          sx={{
            display: { xs: 'none', md: 'block' },
            width: DRAWER_WIDTH,
            flexShrink: 0,
            borderRight: '1px solid #e5e7eb',
            bgcolor: '#f8fafc',
          }}
        >
          {drawerContent}
        </Box>

        {/* Main Content */}
        <Box
          component="main"
          sx={{
            flexGrow: 1,
            minWidth: 0,
            p: { xs: 2, sm: 3, md: 4 },
            bgcolor: 'background.default',
          }}
        >
          <Outlet />
        </Box>
      </Box>
    </Box>
  );
};

export default DashboardLayout;
