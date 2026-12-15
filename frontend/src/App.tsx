import { Navigate, Route, Routes, useLocation } from 'react-router';
import { useAuth } from './auth/AuthContext';
import { Layout } from './components/Layout';
import { Customer } from './pages/Customer';
import { Customers } from './pages/Customers';
import { Invoice } from './pages/Invoice';
import { Invoices } from './pages/Invoices';
import { Login } from './pages/Login';
import { Placeholder } from './pages/Placeholder';
import { Plan } from './pages/Plan';
import { Plans } from './pages/Plans';
import { Reconciliation } from './pages/Reconciliation';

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
        <Route path="/customers" element={<Customers />} />
        <Route path="/customers/:id" element={<Customer />} />
        <Route path="/invoices" element={<Invoices />} />
        <Route path="/invoices/:number" element={<Invoice />} />
        <Route path="/plans" element={<Plans />} />
        <Route path="/plans/:code" element={<Plan />} />
        <Route path="/reconciliation" element={<Reconciliation />} />
        <Route path="/events" element={<Placeholder title="Events" />} />
        <Route path="*" element={<Placeholder title="Page not found" />} />
      </Route>
    </Routes>
  );
}
