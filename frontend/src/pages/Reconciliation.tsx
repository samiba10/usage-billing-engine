import { useMemo, useState } from 'react';
import { Link } from 'react-router';
import { fetchJson } from '../api/client';
import type { ReconciliationRow, ReconStatus } from '../api/types';
import { useApi } from '../api/useApi';
import { ActionButton } from '../components/ActionButton';
import { AdminOnly } from '../components/AdminOnly';
import { ErrorBox } from '../components/ErrorBox';
import { StatusBadge } from '../components/StatusBadge';
import { Table } from '../components/Table';
import { formatQuantity, formatSignedQuantity } from '../lib/format';

/** Problems first. */
const ORDER: Record<ReconStatus, number> = { MISMATCH: 0, UNBILLED: 1, OK: 2 };

function summary(rows: ReconciliationRow[]): string {
  const count = (s: ReconStatus) => rows.filter((r) => r.status === s).length;
  const m = count('MISMATCH');
  return `${m} ${m === 1 ? 'mismatch' : 'mismatches'} · ${count('UNBILLED')} unbilled · ${count('OK')} ok`;
}

export function Reconciliation() {
  const latest = useApi<ReconciliationRow[]>('/v1/reconciliation');
  const [ran, setRan] = useState<ReconciliationRow[] | null>(null);
  const [status, setStatus] = useState<'' | ReconStatus>('');
  const [runError, setRunError] = useState<unknown>(null);

  const all = ran ?? latest.data;
  const rows = useMemo(
    () =>
      (all ?? [])
        .filter((r) => !status || r.status === status)
        .sort((a, b) => ORDER[a.status] - ORDER[b.status] || a.periodId - b.periodId),
    [all, status],
  );

  async function runNow() {
    setRunError(null);
    try {
      setRan(await fetchJson<ReconciliationRow[]>('/v1/reconciliation/run', { method: 'POST' }));
    } catch (e) {
      setRunError(e);
    }
  }

  return (
    <div className="space-y-4">
      <div className="flex flex-wrap items-end justify-between gap-4">
        <div>
          <h1 className="text-xl font-semibold">Reconciliation</h1>
          <p className="text-sm text-slate-500">
            Per invoiced period and meter: usage from the events against the quantity billed by all the period's
            documents. Runs nightly after re-rating.
          </p>
          {all && <p className="mt-1 text-sm font-medium">{summary(all)}</p>}
        </div>
        <div className="flex items-center gap-3">
          <label className="text-sm text-slate-600">
            Status{' '}
            <select
              value={status}
              onChange={(e) => setStatus(e.target.value as '' | ReconStatus)}
              className="ml-1 rounded-md border border-slate-300 px-2 py-1.5 text-sm"
            >
              <option value="">All</option>
              <option value="MISMATCH">Mismatch</option>
              <option value="UNBILLED">Unbilled</option>
              <option value="OK">OK</option>
            </select>
          </label>
          <AdminOnly>
            <ActionButton label="Run now" onClick={runNow} />
          </AdminOnly>
        </div>
      </div>
      {runError !== null && <ErrorBox error={runError} />}
      {latest.error !== null && <ErrorBox error={latest.error} />}
      {latest.loading && !all && <p className="text-sm text-slate-500">Loading…</p>}
      {all && (
        <Table
          label="Reconciliation rows"
          rows={rows}
          rowKey={(r) => `${r.periodId}-${r.meterCode}`}
          empty={status ? 'No rows with this status.' : 'No invoiced periods yet, or no run yet.'}
          columns={[
            { header: 'Period', mono: true, cell: (r) => r.periodId },
            {
              header: 'Customer',
              mono: true,
              cell: (r) => (
                <Link to={`/customers/${r.customerId}`} className="text-sky-700 hover:underline">
                  {r.customerId}
                </Link>
              ),
            },
            { header: 'Meter', mono: true, cell: (r) => r.meterCode },
            { header: 'Usage', align: 'right', mono: true, cell: (r) => formatQuantity(r.rawQuantity) },
            { header: 'Billed', align: 'right', mono: true, cell: (r) => formatQuantity(r.billedQuantity) },
            { header: 'Diff', align: 'right', mono: true, cell: (r) => formatSignedQuantity(r.diff) },
            { header: 'Status', cell: (r) => <StatusBadge status={r.status} /> },
          ]}
        />
      )}
      <p className="text-xs text-slate-500">
        MISMATCH: billed differs from usage (late events not yet re-rated). UNBILLED: usage no price covers (a meter
        the plan does not price, or usage after a cancellation).
      </p>
    </div>
  );
}
