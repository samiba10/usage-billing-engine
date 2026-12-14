import type { ReactNode } from 'react';
import { useAuth } from '../auth/AuthContext';

/** Renders its children for admins only. The API still enforces the role (403 for a viewer). */
export function AdminOnly({ children }: { children: ReactNode }) {
  const { isAdmin } = useAuth();
  return isAdmin ? <>{children}</> : null;
}
