import React from 'react';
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
  Avatar
} from '@mui/material';
import { Users, LogOut, Activity, Settings, LayoutDashboard } from 'lucide-react';

const DRAWER_WIDTH = 260;

const DashboardLayout: React.FC = () => {
  const navigate = useNavigate();
  const location = useLocation();

  const handleLogout = () => {
    localStorage.removeItem('token');
    localStorage.removeItem('refreshToken');
    navigate('/login');
  };

  const navItems = [
    { text: 'Dashboard', icon: <LayoutDashboard size={20} />, path: '/' },
    { text: 'Patients', icon: <Users size={20} />, path: '/patients' },
    { text: 'Settings', icon: <Settings size={20} />, path: '/settings' },
  ];

  return (
    <Box sx={{ display: 'flex', minHeight: '100vh' }}>
      <AppBar 
        position="fixed" 
        sx={{ 
          zIndex: (theme) => theme.zIndex.drawer + 1,
          bgcolor: '#ffffff',
          color: 'text.primary',
          boxShadow: '0 1px 3px 0 rgb(0 0 0 / 0.1), 0 1px 2px -1px rgb(0 0 0 / 0.1)'
        }}
      >
        <Toolbar>
          <Box sx={{ display: 'flex', alignItems: 'center', width: DRAWER_WIDTH - 24 }}>
            <Activity size={28} color="#005ea2" />
            <Typography variant="h6" noWrap component="div" sx={{ ml: 1, fontWeight: 700, color: '#005ea2' }}>
              Patient Insights
            </Typography>
          </Box>
          <Box sx={{ flexGrow: 1 }} />
          <Box sx={{ display: 'flex', alignItems: 'center', gap: 2 }}>
            <Typography variant="body2" sx={{ fontWeight: 500 }}>Dr. Staff Member</Typography>
            <Avatar sx={{ width: 32, height: 32, bgcolor: 'primary.main' }}>S</Avatar>
          </Box>
        </Toolbar>
      </AppBar>
      
      <Drawer
        variant="permanent"
        sx={{
          width: DRAWER_WIDTH,
          flexShrink: 0,
          [`& .MuiDrawer-paper`]: { 
            width: DRAWER_WIDTH, 
            boxSizing: 'border-box',
            borderRight: '1px solid #e5e7eb',
            bgcolor: '#f8fafc'
          },
        }}
      >
        <Toolbar />
        <Box sx={{ overflow: 'auto', mt: 2 }}>
          <List>
            {navItems.map((item) => (
              <ListItem key={item.text} disablePadding sx={{ mb: 0.5, px: 2 }}>
                <ListItemButton 
                  selected={location.pathname.startsWith(item.path) && (item.path !== '/' || location.pathname === '/')}
                  onClick={() => navigate(item.path)}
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
                      }
                    }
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
        <Box sx={{ flexGrow: 1 }} />
        <Box sx={{ p: 2, borderTop: '1px solid #e5e7eb' }}>
          <ListItem disablePadding>
            <ListItemButton onClick={handleLogout} sx={{ borderRadius: 1 }}>
              <ListItemIcon sx={{ minWidth: 40, color: 'error.main' }}>
                <LogOut size={20} />
              </ListItemIcon>
              <ListItemText primary={<Typography sx={{ color: 'error.main', fontWeight: 500 }}>Sign Out</Typography>} />
            </ListItemButton>
          </ListItem>
        </Box>
      </Drawer>
      
      <Box component="main" sx={{ flexGrow: 1, p: 4, mt: 8, bgcolor: 'background.default' }}>
        <Outlet />
      </Box>
    </Box>
  );
};

export default DashboardLayout;
