import { ApiError } from '../api/client';

function messageOf(error: unknown): string {
  if (error instanceof ApiError && error.status === 403) return 'Admins only: your role cannot do this.';
  if (error instanceof ApiError && error.status === 401) return 'Your session has ended. Sign out and sign in again.';
  return error instanceof Error ? error.message : 'Something went wrong';
}

/** Shows a failed call the way the API reported it: the error code and its message. */
export function ErrorBox({ error }: { error: unknown }) {
  const code = error instanceof ApiError && error.code !== 'unknown' ? error.code : null;
  return (
    <div role="alert" className="rounded-md border border-red-200 bg-red-50 px-4 py-3 text-sm text-red-800">
      {code && <span className="mr-2 font-mono text-xs font-semibold uppercase">{code}</span>}
      {messageOf(error)}
    </div>
  );
}
