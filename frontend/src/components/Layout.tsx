import { NavLink, Outlet } from 'react-router';
import { useAuth } from '../auth/AuthContext';

const NAV = [
  { to: '/customers', label: 'Customers' },
  { to: '/invoices', label: 'Invoices' },
  { to: '/plans', label: 'Plans' },
  { to: '/reconciliation', label: 'Reconciliation' },
  { to: '/events', label: 'Events' },
];

export function Layout() {
  const { user, logout } = useAuth();
  return (
    <div className="flex min-h-screen">
      <aside className="w-56 shrink-0 border-r border-slate-200 bg-white">
        <div className="px-5 py-5 text-sm font-semibold tracking-tight">Usage Billing</div>
        <nav className="flex flex-col gap-0.5 px-3">
          {NAV.map((item) => (
            <NavLink
              key={item.to}
              to={item.to}
              className={({ isActive }) =>
                `rounded-md px-3 py-2 text-sm ${isActive ? 'bg-slate-900 text-white' : 'text-slate-600 hover:bg-slate-100'}`
              }
            >
              {item.label}
            </NavLink>
          ))}
        </nav>
      </aside>
      <div className="flex min-w-0 flex-1 flex-col">
        <header className="flex items-center justify-end gap-3 border-b border-slate-200 bg-white px-6 py-3 text-sm">
          <span className="font-medium">{user?.username}</span>
          <span className="rounded bg-slate-100 px-2 py-0.5 font-mono text-xs text-slate-600">{user?.role}</span>
          <button onClick={logout} className="rounded-md px-2 py-1 text-slate-600 hover:bg-slate-100">
            Sign out
          </button>
        </header>
        <main className="flex-1 px-8 py-6">
          <Outlet />
        </main>
      </div>
    </div>
  );
}
