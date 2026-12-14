import { act, renderHook } from '@testing-library/react';
import type { ReactNode } from 'react';
import { AuthProvider, useAuth } from './AuthContext';

const wrapper = ({ children }: { children: ReactNode }) => <AuthProvider>{children}</AuthProvider>;

function meResponds(status: number, body: string) {
  return vi.spyOn(globalThis, 'fetch').mockResolvedValue(
    new Response(body, { status, headers: { 'Content-Type': 'application/json' } }),
  );
}

describe('useAuth', () => {
  it('logs in through /v1/me and keeps the credentials for the tab', async () => {
    const fetchMock = meResponds(200, '{"username":"admin","role":"ADMIN"}');
    const { result } = renderHook(() => useAuth(), { wrapper });

    await act(() => result.current.login('admin', 'admin-dev-password'));

    expect(fetchMock.mock.calls[0]?.[0]).toBe('/v1/me');
    expect(result.current.user).toEqual({ username: 'admin', role: 'ADMIN' });
    expect(result.current.isAdmin).toBe(true);
    expect(sessionStorage.getItem('billing.auth')).not.toBeNull();
  });

  it('rejects a wrong password with a readable message and stores nothing', async () => {
    meResponds(401, '');
    const { result } = renderHook(() => useAuth(), { wrapper });

    await expect(act(() => result.current.login('admin', 'wrong'))).rejects.toThrow('Wrong username or password');

    expect(result.current.user).toBeNull();
    expect(sessionStorage.getItem('billing.auth')).toBeNull();
  });

  it('logout clears the stored credentials', async () => {
    meResponds(200, '{"username":"admin","role":"ADMIN"}');
    const { result } = renderHook(() => useAuth(), { wrapper });
    await act(() => result.current.login('admin', 'admin-dev-password'));

    act(() => result.current.logout());

    expect(result.current.user).toBeNull();
    expect(sessionStorage.getItem('billing.auth')).toBeNull();
  });

  it('a viewer is not an admin', async () => {
    meResponds(200, '{"username":"viewer","role":"VIEWER"}');
    const { result } = renderHook(() => useAuth(), { wrapper });

    await act(() => result.current.login('viewer', 'viewer-dev-password'));

    expect(result.current.isAdmin).toBe(false);
  });

  it('restores the session after a page refresh', () => {
    sessionStorage.setItem('billing.auth', JSON.stringify({ token: 'dmlld2VyOng=', user: { username: 'viewer', role: 'VIEWER' } }));

    const { result } = renderHook(() => useAuth(), { wrapper });

    expect(result.current.user).toEqual({ username: 'viewer', role: 'VIEWER' });
  });
});
