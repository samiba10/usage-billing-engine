import { Navigate, Route, Routes, useLocation } from 'react-router';
import { useAuth } from './auth/AuthContext';
import { Layout } from './components/Layout';
import { Login } from './pages/Login';
import { Placeholder } from './pages/Placeholder';

/** Signed-out users go to /login, which sends them back to the page they asked for. */
function RequireAuth() {
  const { user } = useAuth();
  const location = useLocation();
  if (!user) return <Navigate to="/login" replace state={{ from: location.pathname + location.search }} />;
  return <Layout />;
}

export function AppRoutes() {
  return (
    <Routes>
      <Route path="/login" element={<Login />} />
      <Route element={<RequireAuth />}>
        <Route path="/" element={<Navigate to="/customers" replace />} />
        <Route path="/customers" element={<Placeholder title="Customers" />} />
        <Route path="/customers/:id" element={<Placeholder title="Customer" param="id" />} />
        <Route path="/invoices" element={<Placeholder title="Invoices" />} />
        <Route path="/invoices/:number" element={<Placeholder title="Invoice" param="number" />} />
        <Route path="/plans" element={<Placeholder title="Plans" />} />
        <Route path="/plans/:code" element={<Placeholder title="Plan" param="code" />} />
        <Route path="/reconciliation" element={<Placeholder title="Reconciliation" />} />
        <Route path="/events" element={<Placeholder title="Events" />} />
        <Route path="*" element={<Placeholder title="Page not found" />} />
      </Route>
    </Routes>
  );
}
