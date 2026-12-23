import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest';
import axios from 'axios';
import api from '../axios';

describe('axios refresh token interceptor', () => {
  const originalAdapter = api.defaults.adapter;

  beforeEach(() => {
    localStorage.clear();
    vi.restoreAllMocks();
  });

  afterEach(() => {
    api.defaults.adapter = originalAdapter;
    vi.restoreAllMocks();
  });

  it('refreshes expired access token on 401 and retries original request', async () => {
    localStorage.setItem('token', 'expired-access-token');
    localStorage.setItem('refreshToken', 'valid-refresh-token');

    const postSpy = vi.spyOn(axios, 'post').mockResolvedValueOnce({
      data: {
        accessToken: 'fresh-access-token',
        refreshToken: 'fresh-refresh-token',
      },
    });

    let attempts = 0;
    api.defaults.adapter = async (config) => {
      attempts++;
      if (attempts === 1) {
        const err: any = new Error('Unauthorized');
        err.config = config;
        err.response = { status: 401, data: { message: 'Expired' } };
        throw err;
      }
      return {
        data: { ok: true, authHeader: config.headers?.Authorization },
        status: 200,
        statusText: 'OK',
        headers: {},
        config,
      };
    };

    const res = await api.get('/api/patients');

    expect(attempts).toBe(2);
    expect(postSpy).toHaveBeenCalledWith(
      expect.stringContaining('/api/auth/refresh'),
      { refreshToken: 'valid-refresh-token' }
    );
    expect(localStorage.getItem('token')).toBe('fresh-access-token');
    expect(localStorage.getItem('refreshToken')).toBe('fresh-refresh-token');
    expect(res.data.authHeader).toBe('Bearer fresh-access-token');
  });

  it('clears tokens when refresh fails', async () => {
    localStorage.setItem('token', 'expired-access-token');
    localStorage.setItem('refreshToken', 'expired-refresh-token');

    vi.spyOn(axios, 'post').mockRejectedValueOnce({ response: { status: 401 } });

    api.defaults.adapter = async (config) => {
      const err: any = new Error('Unauthorized');
      err.config = config;
      err.response = { status: 401, data: {} };
      throw err;
    };

    await expect(api.get('/api/patients')).rejects.toBeDefined();
    expect(localStorage.getItem('token')).toBeNull();
    expect(localStorage.getItem('refreshToken')).toBeNull();
  });
});
