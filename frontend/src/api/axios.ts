import axios, { type AxiosRequestConfig } from 'axios';

const baseURL = import.meta.env.VITE_API_URL || '';

const api = axios.create({
  baseURL,
});

interface RetryableRequestConfig extends AxiosRequestConfig {
  _retry?: boolean;
}

let refreshPromise: Promise<string> | null = null;

function clearTokensAndRedirect(): void {
  localStorage.removeItem('token');
  localStorage.removeItem('refreshToken');
  if (window.location.pathname !== '/login') {
    window.location.href = '/login';
  }
}

async function requestNewAccessToken(refreshToken: string): Promise<string> {
  const response = await axios.post(`${baseURL}/api/auth/refresh`, { refreshToken });
  const newAccessToken: string = response.data.accessToken;
  if (!newAccessToken) {
    throw new Error('Missing accessToken in refresh response');
  }
  localStorage.setItem('token', newAccessToken);
  if (response.data.refreshToken) {
    localStorage.setItem('refreshToken', response.data.refreshToken);
  }
  return newAccessToken;
}

api.interceptors.request.use(
  (config) => {
    const token = localStorage.getItem('token');
    if (token) {
      config.headers.Authorization = `Bearer ${token}`;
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
    const isAuthEndpoint =
      requestUrl.includes('/api/auth/login') ||
      requestUrl.includes('/api/auth/register') ||
      requestUrl.includes('/api/auth/refresh');

    if (status === 401 && originalRequest && !originalRequest._retry && !isAuthEndpoint) {
      const refreshToken = localStorage.getItem('refreshToken');
      if (refreshToken) {
        originalRequest._retry = true;
        try {
          if (!refreshPromise) {
            refreshPromise = requestNewAccessToken(refreshToken).finally(() => {
              refreshPromise = null;
            });
          }
          const newAccessToken = await refreshPromise;
          originalRequest.headers = {
            ...originalRequest.headers,
            Authorization: `Bearer ${newAccessToken}`,
          };
          return api(originalRequest);
        } catch (refreshError) {
          clearTokensAndRedirect();
          return Promise.reject(refreshError);
        }
      }
      clearTokensAndRedirect();
    } else if (status === 401 && !isAuthEndpoint) {
      clearTokensAndRedirect();
    }

    return Promise.reject(error);
  }
);

export default api;
