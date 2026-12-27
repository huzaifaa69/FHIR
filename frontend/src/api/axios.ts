import axios, { type AxiosRequestConfig } from 'axios';

const baseURL = import.meta.env.VITE_API_URL || '';

const api = axios.create({
  baseURL,
  withCredentials: true,
  xsrfCookieName: 'XSRF-TOKEN',
  xsrfHeaderName: 'X-XSRF-TOKEN',
  withXSRFToken: true,
});

interface RetryableRequestConfig extends AxiosRequestConfig {
  _retry?: boolean;
}

let refreshPromise: Promise<void> | null = null;
let csrfPromise: Promise<string | null> | null = null;

export function getCookieValue(name: string): string | null {
  if (typeof document === 'undefined' || !document.cookie) {
    return null;
  }
  const escaped = name.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
  const match = document.cookie.match(new RegExp(`(?:^|;\\s*)${escaped}=([^;]*)`));
  return match ? decodeURIComponent(match[1]) : null;
}

async function ensureCsrfToken(): Promise<string | null> {
  const existing = getCookieValue('XSRF-TOKEN');
  if (existing) {
    return existing;
  }
  if (!csrfPromise) {
    csrfPromise = axios
      .get(`${baseURL}/api/auth/csrf`, { withCredentials: true })
      .then(() => getCookieValue('XSRF-TOKEN'))
      .catch(() => null)
      .finally(() => {
        csrfPromise = null;
      });
  }
  return csrfPromise;
}

function redirectToLogin(): void {
  if (
    typeof window !== 'undefined' &&
    window.location.pathname !== '/login' &&
    window.location.pathname !== '/register'
  ) {
    window.location.href = '/login';
  }
}

async function rotateSessionCookies(): Promise<void> {
  const csrfToken = await ensureCsrfToken();
  await axios.post(
    `${baseURL}/api/auth/refresh`,
    {},
    {
      withCredentials: true,
      headers: csrfToken ? { 'X-XSRF-TOKEN': csrfToken } : undefined,
    }
  );
}

api.interceptors.request.use(
  async (config) => {
    config.withCredentials = true;
    const method = (config.method || 'get').toLowerCase();
    const isMutating = method === 'post' || method === 'put' || method === 'patch' || method === 'delete';

    if (isMutating) {
      const csrfToken = await ensureCsrfToken();
      if (csrfToken) {
        config.headers = config.headers ?? {};
        (config.headers as Record<string, string>)['X-XSRF-TOKEN'] = csrfToken;
      }
    }
    return config;
  },
  (error) => Promise.reject(error)
);

api.interceptors.response.use(
  (response) => response,
  async (error) => {
    const originalRequest = error.config as RetryableRequestConfig | undefined;
    const status = error.response?.status;
    const requestUrl = originalRequest?.url || '';
    const isAuthLifecycleEndpoint =
      requestUrl.includes('/api/auth/login') ||
      requestUrl.includes('/api/auth/register') ||
      requestUrl.includes('/api/auth/refresh') ||
      requestUrl.includes('/api/auth/logout') ||
      requestUrl.includes('/api/auth/csrf');

    if (status === 401 && originalRequest && !originalRequest._retry && !isAuthLifecycleEndpoint) {
      originalRequest._retry = true;
      try {
        if (!refreshPromise) {
          refreshPromise = rotateSessionCookies().finally(() => {
            refreshPromise = null;
          });
        }
        await refreshPromise;
        return api(originalRequest);
      } catch (refreshError) {
        if (!requestUrl.includes('/api/auth/me')) {
          redirectToLogin();
        }
        return Promise.reject(refreshError);
      }
    } else if (status === 401 && !isAuthLifecycleEndpoint && !requestUrl.includes('/api/auth/me')) {
      redirectToLogin();
    }

    return Promise.reject(error);
  }
);

export default api;
