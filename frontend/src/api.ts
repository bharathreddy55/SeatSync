import axios, { isAxiosError, type InternalAxiosRequestConfig } from 'axios';
import { clearSession, readSession, saveSession, withSessionLock, type Session } from './session';

let rawBaseURL = import.meta.env.VITE_API_BASE_URL || '';

// Normalize common invalid configuration string fallbacks
if (rawBaseURL === 'undefined' || rawBaseURL === 'null' || !rawBaseURL.trim()) {
  rawBaseURL = '';
}

// If baseURL is a domain/host missing a protocol scheme, prepend the appropriate one
if (rawBaseURL && !rawBaseURL.startsWith('http://') && !rawBaseURL.startsWith('https://') && !rawBaseURL.startsWith('/')) {
  if (rawBaseURL.includes('localhost') || rawBaseURL.includes('127.0.0.1')) {
    rawBaseURL = `http://${rawBaseURL}`;
  } else {
    rawBaseURL = `https://${rawBaseURL}`;
  }
}

const options = rawBaseURL ? { baseURL: rawBaseURL } : {};
const api = axios.create(options);
const sessionApi = axios.create({ ...options, withCredentials: true });
const sessionHeader = 'X-SeatSync-Session';
const refreshes = new Map<string, Promise<Session | null>>();
const publicAuth = /^\/api\/auth\/(login|register|refresh|logout|forgot-password|reset-password)(\?|$)/;

type SessionRequest = InternalAxiosRequestConfig & {
  sessionId?: string;
  accessToken?: string;
  retried?: boolean;
};

api.interceptors.request.use((config: SessionRequest) => {
  if (publicAuth.test(config.url ?? '')) return config;
  const session = readSession();
  if (config.retried && session?.sessionId !== config.sessionId) {
    throw new axios.CanceledError('The session changed before retrying the request.');
  }
  if (session) {
    config.sessionId = session.sessionId;
    config.accessToken = session.accessToken;
    config.headers.set('Authorization', `Bearer ${session.accessToken}`);
  }
  return config;
});

function refreshSession(sessionId: string, usedToken?: string) {
  const running = refreshes.get(sessionId);
  if (running) return running;
  const refresh = withSessionLock(async () => {
    const current = readSession();
    if (current?.sessionId !== sessionId) return null;
    if (current.accessToken !== usedToken) return current;
    try {
      const { data } = await sessionApi.post<Session>('/api/auth/refresh', undefined, {
        headers: { [sessionHeader]: sessionId },
      });
      const latest = readSession();
      if (latest?.sessionId !== sessionId || data.sessionId !== sessionId) return null;
      if (latest.accessToken !== current.accessToken) return latest;
      saveSession(data);
      return data;
    } catch (error) {
      const latest = readSession();
      if (latest?.sessionId === sessionId && latest.accessToken !== current.accessToken) return latest;
      if (isAxiosError(error) && error.response?.status === 401) clearSession(current);
      throw error;
    }
  }).finally(() => refreshes.delete(sessionId));
  refreshes.set(sessionId, refresh);
  return refresh;
}

api.interceptors.response.use(response => response, async error => {
  const request = error.config as SessionRequest | undefined;
  if (error.response?.status !== 401 || !request?.sessionId || request.retried) throw error;
  const session = await refreshSession(request.sessionId, request.accessToken);
  if (!session) throw error;
  request.retried = true;
  return api(request);
});

export async function logoutSession() {
  const started = readSession();
  if (!started) return;
  await withSessionLock(async () => {
    const current = readSession();
    if (current?.sessionId !== started.sessionId) return;
    try {
      await sessionApi.post('/api/auth/logout', undefined, {
        headers: { [sessionHeader]: current.sessionId },
      });
    } catch (error) {
      if (!isAxiosError(error) || error.response?.status !== 401) throw error;
    }
    clearSession(current);
  });
}

export const getErrorMessage = (err: any, fallback: string = 'An error occurred'): string => {
  if (err.response?.data) {
    const data = err.response.data;
    if (typeof data === 'object') {
      if (data.error) {
        return data.error;
      }
      if (data.message) {
        return data.message;
      }
      // Check for validation error map: { field: message }
      const messages = Object.entries(data)
        .map(([_, msg]) => `${msg}`)
        .join(', ');
      if (messages) {
        return messages;
      }
    } else if (typeof data === 'string') {
      return data;
    }
  }
  return err.message || fallback;
};

export default api;
