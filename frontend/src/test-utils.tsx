import { render } from '@testing-library/react';
import type { ReactElement } from 'react';
import { MemoryRouter, Route, Routes } from 'react-router';
import { ApiError } from './api/client';
import { AuthProvider } from './auth/AuthContext';

/** Renders `element` at `path` (matched by `pattern`) inside the app's providers, signed in as `role`. */
export function renderPage(element: ReactElement, path: string, pattern = path, role: 'ADMIN' | 'VIEWER' = 'VIEWER') {
  sessionStorage.setItem('billing.auth', JSON.stringify({ token: 'eA==', user: { username: role.toLowerCase(), role } }));
  return render(
    <AuthProvider>
      <MemoryRouter initialEntries={[path]}>
        <Routes>
          <Route path={pattern} element={element} />
          <Route path="*" element={<div>other page</div>} />
        </Routes>
      </MemoryRouter>
    </AuthProvider>,
  );
}

/** A fake `fetchJson`: answers by path (query string included), or rejects like the API for unknown paths. */
export function fakeApi(routes: Record<string, unknown>) {
  return async (path: string) => {
    if (!(path in routes)) throw new ApiError(404, 'not_mocked', `No mock for ${path}`);
    const value = routes[path];
    if (value instanceof Error) throw value;
    return value;
  };
}
