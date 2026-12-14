import { ApiError } from '../api/client';

/** Shows a failed call the way the API reported it: the error code and its message. */
export function ErrorBox({ error }: { error: unknown }) {
  const code = error instanceof ApiError ? error.code : null;
  const message = error instanceof Error ? error.message : 'Something went wrong';
  return (
    <div role="alert" className="rounded-md border border-red-200 bg-red-50 px-4 py-3 text-sm text-red-800">
      {code && <span className="mr-2 font-mono text-xs font-semibold uppercase">{code}</span>}
      {message}
    </div>
  );
}
