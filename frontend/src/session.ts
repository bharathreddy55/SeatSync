export interface Session {
  sessionId: string;
  accessToken: string;
  refreshToken: string;
  id: number;
  name: string;
  email: string;
  role: string;
}

const storageKey = 'seatsync.session';
const changeEvent = 'seatsync:session';

export function readSession(): Session | null {
  try {
    const session = JSON.parse(localStorage.getItem(storageKey) ?? 'null') as Session | null;
    return session?.sessionId && session.accessToken && session.refreshToken ? session : null;
  } catch {
    return null;
  }
}

export function saveSession(session: Session) {
  localStorage.setItem(storageKey, JSON.stringify(session));
  window.dispatchEvent(new Event(changeEvent));
}

export function clearSession(expected: Session) {
  const current = readSession();
  if (current?.sessionId === expected.sessionId && current.refreshToken === expected.refreshToken) {
    localStorage.removeItem(storageKey);
    window.dispatchEvent(new Event(changeEvent));
  }
}

export function watchSession(listener: () => void) {
  const onStorage = (event: StorageEvent) => {
    if (event.key === storageKey || event.key === null) listener();
  };
  window.addEventListener(changeEvent, listener);
  window.addEventListener('storage', onStorage);
  return () => {
    window.removeEventListener(changeEvent, listener);
    window.removeEventListener('storage', onStorage);
  };
}

export function withSessionLock<T>(sessionId: string, action: () => Promise<T>): Promise<T> {
  return navigator.locks ? navigator.locks.request(`seatsync.session.${sessionId}`, action) : action();
}
