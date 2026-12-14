import { useMemo, useState } from 'react';
import { Link } from 'react-router';
import type { Customer } from '../api/types';
import { useApi } from '../api/useApi';
import { ErrorBox } from '../components/ErrorBox';
import { Table } from '../components/Table';

export function Customers() {
  const { data, error, loading } = useApi<Customer[]>('/v1/customers');
  const [filter, setFilter] = useState('');

  const rows = useMemo(() => {
    const needle = filter.trim().toLowerCase();
    if (!data || !needle) return data ?? [];
    return data.filter((c) => c.externalRef.toLowerCase().includes(needle) || c.name.toLowerCase().includes(needle));
  }, [data, filter]);

  return (
    <div className="space-y-4">
      <div className="flex items-end justify-between gap-4">
        <div>
          <h1 className="text-xl font-semibold">Customers</h1>
          {data && (
            <p className="text-sm text-slate-500">
              {rows.length === data.length ? `${data.length} customers` : `${rows.length} of ${data.length} customers`}
            </p>
          )}
        </div>
        <input
          type="search"
          aria-label="Filter customers"
          placeholder="Filter by ref or name"
          value={filter}
          onChange={(e) => setFilter(e.target.value)}
          className="w-64 rounded-md border border-slate-300 px-3 py-1.5 text-sm"
        />
      </div>
      {error !== null && <ErrorBox error={error} />}
      {loading && <p className="text-sm text-slate-500">Loading…</p>}
      {data && (
        <Table
          label="Customers"
          rows={rows}
          rowKey={(c) => c.id}
          empty={filter ? 'No customer matches the filter.' : 'No customers yet.'}
          columns={[
            {
              header: 'External ref',
              mono: true,
              cell: (c) => (
                <Link to={`/customers/${c.id}`} className="text-sky-700 hover:underline">
                  {c.externalRef}
                </Link>
              ),
            },
            { header: 'Name', cell: (c) => c.name },
            { header: 'Id', align: 'right', mono: true, cell: (c) => c.id },
          ]}
        />
      )}
    </div>
  );
}
