import { Link } from 'react-router';
import type { PlanSummary } from '../api/types';
import { useApi } from '../api/useApi';
import { ErrorBox } from '../components/ErrorBox';
import { Table } from '../components/Table';

export function Plans() {
  const { data, error, loading } = useApi<PlanSummary[]>('/v1/plans');
  return (
    <div className="space-y-4">
      <div>
        <h1 className="text-xl font-semibold">Plans</h1>
        <p className="text-sm text-slate-500">Each plan has dated price versions; a version locks once a subscription uses it.</p>
      </div>
      {error !== null && <ErrorBox error={error} />}
      {loading && <p className="text-sm text-slate-500">Loading…</p>}
      {data && (
        <Table
          label="Plans"
          rows={data}
          rowKey={(p) => p.code}
          empty="No plans yet."
          columns={[
            {
              header: 'Code',
              mono: true,
              cell: (p) => (
                <Link to={`/plans/${p.code}`} className="text-sky-700 hover:underline">
                  {p.code}
                </Link>
              ),
            },
            { header: 'Name', cell: (p) => p.name },
            { header: 'Versions', align: 'right', mono: true, cell: (p) => p.versions },
          ]}
        />
      )}
    </div>
  );
}
