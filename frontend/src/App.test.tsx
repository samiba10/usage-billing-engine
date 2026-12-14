import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router';
import { AppRoutes } from './App';
import { AuthProvider } from './auth/AuthContext';
import { AdminOnly } from './components/AdminOnly';

function renderAt(path: string) {
  return render(
    <AuthProvider>
      <MemoryRouter initialEntries={[path]}>
        <AppRoutes />
      </MemoryRouter>
    </AuthProvider>,
  );
}

function signedInAs(username: string, role: 'ADMIN' | 'VIEWER') {
  sessionStorage.setItem('billing.auth', JSON.stringify({ token: 'eA==', user: { username, role } }));
}

describe('routes', () => {
  it('sends a signed-out user to login and back to the page they asked for', async () => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValue(
      new Response('{"username":"viewer","role":"VIEWER"}', { status: 200, headers: { 'Content-Type': 'application/json' } }),
    );
    renderAt('/invoices/INV-000003');

    await userEvent.type(screen.getByLabelText('Username'), 'viewer');
    await userEvent.type(screen.getByLabelText('Password'), 'viewer-dev-password');
    await userEvent.click(screen.getByRole('button', { name: 'Sign in' }));

    expect(await screen.findByRole('heading', { name: 'Invoice INV-000003' })).toBeInTheDocument();
    expect(screen.getByText('viewer')).toBeInTheDocument();
  });

  it('shows a wrong password inline', async () => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValue(new Response('', { status: 401 }));
    renderAt('/customers');

    await userEvent.type(screen.getByLabelText('Username'), 'admin');
    await userEvent.type(screen.getByLabelText('Password'), 'wrong');
    await userEvent.click(screen.getByRole('button', { name: 'Sign in' }));

    expect(await screen.findByRole('alert')).toHaveTextContent('Wrong username or password');
  });

  it('opens a deep link directly when already signed in', () => {
    signedInAs('admin', 'ADMIN');
    renderAt('/customers/42');

    expect(screen.getByRole('heading', { name: 'Customer 42' })).toBeInTheDocument();
  });

  it('sign out returns to the login page', async () => {
    signedInAs('admin', 'ADMIN');
    renderAt('/customers');

    await userEvent.click(screen.getByRole('button', { name: 'Sign out' }));

    expect(screen.getByRole('button', { name: 'Sign in' })).toBeInTheDocument();
  });
});

describe('AdminOnly', () => {
  function renderControl() {
    render(
      <AuthProvider>
        <AdminOnly>
          <button>Finalize</button>
        </AdminOnly>
      </AuthProvider>,
    );
  }

  it('shows admin controls to an admin', () => {
    signedInAs('admin', 'ADMIN');
    renderControl();
    expect(screen.getByRole('button', { name: 'Finalize' })).toBeInTheDocument();
  });

  it('hides admin controls from a viewer', () => {
    signedInAs('viewer', 'VIEWER');
    renderControl();
    expect(screen.queryByRole('button', { name: 'Finalize' })).not.toBeInTheDocument();
  });
});
