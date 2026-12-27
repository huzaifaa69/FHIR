import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest';
import axios from 'axios';
import api from '../axios';

describe('axios cookie-based refresh and CSRF interceptor', () => {
  const originalAdapter = api.defaults.adapter;

  beforeEach(() => {
    document.cookie = 'XSRF-TOKEN=; expires=Thu, 01 Jan 1970 00:00:00 GMT; path=/';
    localStorage.clear();
    vi.restoreAllMocks();
  });

  afterEach(() => {
    api.defaults.adapter = originalAdapter;
    vi.restoreAllMocks();
  });

  it('attaches X-XSRF-TOKEN header from cookie on mutating requests without using localStorage', async () => {
    document.cookie = 'XSRF-TOKEN=csrf-cookie-value-123; path=/';

    let seenHeader: unknown;
    let seenCredentials: unknown;
    api.defaults.adapter = async (config) => {
      seenHeader = (config.headers as Record<string, unknown>)?.['X-XSRF-TOKEN'];
      seenCredentials = config.withCredentials;
      return {
        data: { ok: true },
        status: 200,
        statusText: 'OK',
        headers: {},
        config,
      };
    };

    const res = await api.post('/api/patients/sync');

    expect(res.data.ok).toBe(true);
    expect(seenCredentials).toBe(true);
    expect(seenHeader).toBe('csrf-cookie-value-123');
    expect(localStorage.getItem('token')).toBeNull();
    expect(localStorage.getItem('refreshToken')).toBeNull();
  });

  it('rotates HttpOnly cookies on 401 via /api/auth/refresh and retries original request', async () => {
    document.cookie = 'XSRF-TOKEN=csrf-abc; path=/';

    const postSpy = vi.spyOn(axios, 'post').mockResolvedValueOnce({
      data: {
        expiresIn: 900,
        idleTimeoutMinutes: 15,
        user: { id: 'u1', email: 'provider@demo.com', firstName: 'Jordan', lastName: 'Lee', roles: ['PROVIDER'] },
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
        data: { ok: true },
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
      {},
      expect.objectContaining({
        withCredentials: true,
        headers: { 'X-XSRF-TOKEN': 'csrf-abc' },
      })
    );
    expect(res.data.ok).toBe(true);
    // Tokens are never persisted to localStorage
    expect(localStorage.getItem('token')).toBeNull();
    expect(localStorage.getItem('refreshToken')).toBeNull();
  });

  it('rejects cleanly when cookie refresh fails without writing to localStorage', async () => {
    document.cookie = 'XSRF-TOKEN=csrf-abc; path=/';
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
