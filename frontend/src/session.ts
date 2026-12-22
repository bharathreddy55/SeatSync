export interface Session {
  sessionId: string;
  accessToken: string;
  id: number;
  name: string;
  email: string;
  role: string;
}

const storageKey = 'seatsync.session';
const changeEvent = 'seatsync:session';

export function readSession(): Session | null {
  try {
    localStorage.removeItem('refreshToken');
    const session = JSON.parse(localStorage.getItem(storageKey) ?? 'null') as (Session & { refreshToken?: string }) | null;
    if (session && Object.hasOwn(session, 'refreshToken')) {
      localStorage.removeItem(storageKey);
      return null;
    }
    return session?.sessionId && session.accessToken ? session : null;
  } catch {
    return null;
  }
}

export function saveSession({ sessionId, accessToken, id, name, email, role }: Session) {
  localStorage.setItem(storageKey, JSON.stringify({ sessionId, accessToken, id, name, email, role }));
  window.dispatchEvent(new Event(changeEvent));
}

export function clearSession(expected: Session) {
  const current = readSession();
  if (current?.sessionId === expected.sessionId && current.accessToken === expected.accessToken) {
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

export function withSessionLock<T>(action: () => Promise<T>): Promise<T> {
  return navigator.locks ? navigator.locks.request(storageKey, action) : action();
}
