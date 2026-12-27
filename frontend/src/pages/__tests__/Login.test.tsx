import { render, screen, fireEvent, waitFor } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import Login from '../../pages/Login';
import api from '../../api/axios';
import { vi } from 'vitest';

vi.mock('../../api/axios');

describe('Login Page', () => {
  it('renders login form', () => {
    render(
      <MemoryRouter>
        <Login />
      </MemoryRouter>
    );
    expect(screen.getByRole('heading', { name: /Insights/i })).toBeInTheDocument();
    expect(screen.getByLabelText(/Email Address/i)).toBeInTheDocument();
    expect(screen.getByLabelText(/Password/i)).toBeInTheDocument();
  });

  it('displays error on failed login', async () => {
    (api.post as any).mockRejectedValue({ response: { data: { message: 'Invalid email or password' } } });

    render(
      <MemoryRouter>
        <Login />
      </MemoryRouter>
    );

    fireEvent.change(screen.getByLabelText(/Email Address/i), { target: { value: 'test@demo.com' } });
    fireEvent.change(screen.getByLabelText(/Password/i), { target: { value: 'wrongpass' } });
    fireEvent.click(screen.getByRole('button', { name: /Sign In/i }));

    await waitFor(() => {
      expect(screen.getByText(/Invalid email or password/i)).toBeInTheDocument();
    });
  });

  it('displays inactivity notice when redirected after idle logout', () => {
    render(
      <MemoryRouter initialEntries={['/login?reason=idle']}>
        <Login />
      </MemoryRouter>
    );
    expect(screen.getByTestId('idle-logout-notice')).toHaveTextContent(
      /signed out due to inactivity/i
    );
  });
});
