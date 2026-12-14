/** One way to call the API: Basic auth from the signed-in user, errors as {@link ApiError}. */

export class ApiError extends Error {
  constructor(
    readonly status: number,
    readonly code: string,
    message: string,
  ) {
    super(message);
    this.name = 'ApiError';
  }
}

let token: string | null = null;

/** Base64 of `username:password`, UTF-8 safe. */
export function basicToken(username: string, password: string): string {
  const bytes = new TextEncoder().encode(`${username}:${password}`);
  return btoa(String.fromCharCode(...bytes));
}

export function setCredentials(username: string, password: string): void {
  token = basicToken(username, password);
}

export function setToken(value: string | null): void {
  token = value;
}

export function currentToken(): string | null {
  return token;
}

/**
 * Fetches JSON from the API. `X-Requested-With` makes the server answer a bad login with a plain 401
 * (no `WWW-Authenticate`), so the browser never shows its own login box.
 */
export async function fetchJson<T>(path: string, init: RequestInit = {}): Promise<T> {
  const headers = new Headers(init.headers);
  headers.set('X-Requested-With', 'XMLHttpRequest');
  headers.set('Accept', 'application/json');
  if (token) headers.set('Authorization', `Basic ${token}`);
  if (init.body !== undefined && !headers.has('Content-Type')) headers.set('Content-Type', 'application/json');

  const response = await fetch(path, { ...init, headers });
  if (!response.ok) throw await toApiError(response);
  if (response.status === 204) return undefined as T;
  return (await response.json()) as T;
}

async function toApiError(response: Response): Promise<ApiError> {
  const fallback = new ApiError(response.status, 'unknown', `Request failed (${response.status})`);
  if (!(response.headers.get('Content-Type') ?? '').includes('json')) return fallback;
  try {
    const body = (await response.json()) as { code?: unknown; message?: unknown };
    if (typeof body.code !== 'string') return fallback;
    return new ApiError(response.status, body.code, typeof body.message === 'string' ? body.message : body.code);
  } catch {
    return fallback;
  }
}
