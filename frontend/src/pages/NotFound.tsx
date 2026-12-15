import { Link } from 'react-router';

/** Any path the dashboard has no screen for. */
export function NotFound() {
  return (
    <div>
      <h1 className="text-xl font-semibold">Page not found</h1>
      <p className="mt-2 text-sm text-slate-500">
        Nothing lives at this address.{' '}
        <Link to="/customers" className="text-sky-700 hover:underline">
          Go to customers
        </Link>
      </p>
    </div>
  );
}
