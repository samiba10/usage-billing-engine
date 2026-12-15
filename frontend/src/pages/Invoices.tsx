import { useMemo, useState } from 'react';
import { Link } from 'react-router';
import { fetchJson } from '../api/client';
import type { DocumentType, Invoice, JobRun } from '../api/types';
import { useApi } from '../api/useApi';
import { ActionButton } from '../components/ActionButton';
import { AdminOnly } from '../components/AdminOnly';
import { ErrorBox } from '../components/ErrorBox';
import { Notice } from '../components/Notice';
import { StatusBadge } from '../components/StatusBadge';
import { Table } from '../components/Table';
import { formatDate, formatInstant } from '../lib/format';
import { formatCents } from '../lib/money';

const LIMIT = 200;

function plural(n: number, word: string) {
  return `${n} ${word}${n === 1 ? '' : 's'}`;
}

export function Invoices() {
  const list = useApi<Invoice[]>(`/v1/invoices?limit=${LIMIT}`);
  const [type, setType] = useState<'' | DocumentType>('');
  const [notice, setNotice] = useState<string | null>(null);
  const [actionError, setActionError] = useState<unknown>(null);

  const rows = useMemo(() => (list.data ?? []).filter((d) => !type || d.type === type), [list.data, type]);

  async function runJob(path: string, describe: (run: JobRun) => string) {
    setNotice(null);
    setActionError(null);
    try {
      const run = await fetchJson<JobRun>(path, { method: 'POST' });
      setNotice(describe(run));
      list.reload();
    } catch (e) {
      setActionError(e);
    }
  }

  return (
    <div className="space-y-4">
      <div className="flex flex-wrap items-end justify-between gap-4">
        <div>
          <h1 className="text-xl font-semibold">Invoices</h1>
          <p className="text-sm text-slate-500">The newest {LIMIT} documents, newest number first.</p>
        </div>
        <div className="flex items-center gap-3">
          <label className="text-sm text-slate-600">
            Type{' '}
            <select
              value={type}
              onChange={(e) => setType(e.target.value as '' | DocumentType)}
              className="ml-1 rounded-md border border-slate-300 px-2 py-1.5 text-sm"
            >
              <option value="">All</option>
              <option value="INVOICE">Invoices</option>
              <option value="ADJUSTMENT">Adjustments</option>
            </select>
          </label>
          <AdminOnly>
            <ActionButton
              label="Close due periods"
              onClick={() => runJob('/v1/periods/close-due', (r) => `Closed ${plural(r.count, 'period')} in ${r.millis} ms`)}
            />
            <ActionButton
              label="Re-rate due periods"
              onClick={() =>
                runJob('/v1/periods/rerate-due', (r) => `Issued ${plural(r.count, 'adjustment')} in ${r.millis} ms`)
              }
            />
          </AdminOnly>
        </div>
      </div>
      {notice && <Notice>{notice}</Notice>}
      {actionError !== null && <ErrorBox error={actionError} />}
      {list.error !== null && <ErrorBox error={list.error} />}
      {list.loading && !list.data && <p className="text-sm text-slate-500">Loading…</p>}
      {list.data && (
        <Table
          label="Documents"
          rows={rows}
          rowKey={(d) => d.id}
          empty={type ? 'No documents of this type.' : 'No documents yet: periods are invoiced after they close.'}
          columns={[
            {
              header: 'Number',
              mono: true,
              cell: (d) => (
                <Link to={`/invoices/${d.number}`} className="text-sky-700 hover:underline">
                  {d.number}
                </Link>
              ),
            },
            { header: 'Type', cell: (d) => <StatusBadge status={d.type} /> },
            {
              header: 'Customer',
              mono: true,
              cell: (d) => (
                <Link to={`/customers/${d.customerId}`} className="text-sky-700 hover:underline">
                  {d.customerId}
                </Link>
              ),
            },
            { header: 'Period (UTC)', mono: true, cell: (d) => `${formatDate(d.periodFrom)} → ${formatDate(d.periodTo)}` },
            { header: 'Finalized (UTC)', mono: true, cell: (d) => (d.finalizedAt ? formatInstant(d.finalizedAt) : '') },
            { header: 'Total', align: 'right', mono: true, cell: (d) => formatCents(d.totalMinor) },
          ]}
        />
      )}
    </div>
  );
}
