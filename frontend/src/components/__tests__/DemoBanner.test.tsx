import { describe, it, expect, vi, beforeEach } from 'vitest';
import { render, screen, waitFor } from '@testing-library/react';
import '@testing-library/jest-dom';
import DemoBanner, { resetDemoInfoCache } from '../DemoBanner';
import api from '../../api/axios';

vi.mock('../../api/axios');

describe('DemoBanner', () => {
  beforeEach(() => {
    vi.resetAllMocks();
    resetDemoInfoCache();
  });

  it('shows synthetic demo banner when actuator info reports dev/demo profile', async () => {
    (api.get as any).mockResolvedValueOnce({
      data: {
        environment: {
          profiles: ['dev'],
          demoMode: true,
        },
      },
    });

    render(<DemoBanner />);

    await waitFor(() => {
      expect(screen.getByTestId('demo-banner')).toHaveTextContent(
        'Demo with synthetic patients - not real patient data'
      );
    });
    expect(api.get).toHaveBeenCalledWith('/actuator/info');
  });

  it('hides demo banner in prod profile', async () => {
    (api.get as any).mockResolvedValueOnce({
      data: {
        environment: {
          profiles: ['prod'],
          demoMode: false,
        },
      },
    });

    const { container } = render(<DemoBanner />);

    await waitFor(() => {
      expect(api.get).toHaveBeenCalledWith('/actuator/info');
    });
    expect(screen.queryByTestId('demo-banner')).not.toBeInTheDocument();
    expect(container.textContent).toBe('');
  });

  it('hides demo banner silently when actuator info request fails', async () => {
    (api.get as any).mockRejectedValueOnce(new Error('Network error'));

    render(<DemoBanner />);

    await waitFor(() => {
      expect(api.get).toHaveBeenCalledWith('/actuator/info');
    });
    expect(screen.queryByTestId('demo-banner')).not.toBeInTheDocument();
  });
});
