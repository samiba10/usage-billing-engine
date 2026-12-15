import { useState } from 'react';
import { Link, useNavigate, useParams } from 'react-router';
import { fetchJson } from '../api/client';
import type { Invoice as Doc } from '../api/types';
import { useApi } from '../api/useApi';
import { ActionButton } from '../components/ActionButton';
import { AdminOnly } from '../components/AdminOnly';
import { ErrorBox } from '../components/ErrorBox';
import { LinesTable } from '../components/LinesTable';
import { Notice } from '../components/Notice';
import { StatusBadge } from '../components/StatusBadge';
import { Table } from '../components/Table';
import { formatDate, formatInstant } from '../lib/format';
import { formatCents, formatSignedCents, sumCents } from '../lib/money';

export function Invoice() {
  const { number } = useParams();
  const navigate = useNavigate();
  const doc = useApi<Doc>(`/v1/invoices/${number}`);
  const periodDocs = useApi<Doc[]>(doc.data ? `/v1/periods/${doc.data.periodId}/documents` : null);
  const [notice, setNotice] = useState<string | null>(null);
  const [actionError, setActionError] = useState<unknown>(null);

  if (doc.error !== null) return <ErrorBox error={doc.error} />;
  if (!doc.data || doc.data.number !== number) return <p className="text-sm text-slate-500">Loading…</p>;
  const d = doc.data;
  const periodInvoice = periodDocs.data?.find((p) => p.type === 'INVOICE');

  async function rerate() {
    setNotice(null);
    setActionError(null);
    try {
      const adjustment = await fetchJson<Doc | undefined>(`/v1/periods/${d.periodId}/rerate`, { method: 'POST' });
      if (adjustment) {
        periodDocs.reload();
        navigate(`/invoices/${adjustment.number}`);
      } else {
        setNotice('Nothing changed - no document issued');
      }
    } catch (e) {
      setActionError(e);
    }
  }

  return (
    <div className="space-y-8">
      <div className="flex flex-wrap items-start justify-between gap-4">
        <div className="space-y-1">
          <div className="flex items-center gap-3">
            <h1 className="font-mono text-xl font-semibold">{d.number}</h1>
            <StatusBadge status={d.type} />
          </div>
          <p className="text-sm text-slate-600">
            Customer{' '}
            <Link to={`/customers/${d.customerId}`} className="font-mono text-sky-700 hover:underline">
              {d.customerId}
            </Link>{' '}
            · period {formatDate(d.periodFrom)} → {formatDate(d.periodTo)} · finalized{' '}
            {d.finalizedAt && formatInstant(d.finalizedAt)} UTC
          </p>
          {d.type === 'ADJUSTMENT' && periodInvoice && (
            <p className="text-sm text-slate-600">
              Adjusts{' '}
              <Link to={`/invoices/${periodInvoice.number}`} className="font-mono text-sky-700 hover:underline">
                {periodInvoice.number}
              </Link>
              : the difference with everything already billed for the period. A negative amount is a credit.
            </p>
          )}
        </div>
        <AdminOnly>
          <ActionButton label="Re-rate period" onClick={rerate} />
        </AdminOnly>
      </div>
      {notice && <Notice>{notice}</Notice>}
      {actionError !== null && <ErrorBox error={actionError} />}

      <section className="space-y-3">
        <h2 className="text-base font-semibold">Lines</h2>
        <LinesTable label="Lines" lines={d.lines} totalMinor={d.totalMinor} />
      </section>

      <section className="space-y-3">
        <h2 className="text-base font-semibold">Documents of this period</h2>
        <p className="text-sm text-slate-500">
          Finalized documents never change: a later difference is billed as an adjustment. Together they are what
          the period costs today.
        </p>
        {periodDocs.error !== null && <ErrorBox error={periodDocs.error} />}
        {periodDocs.data && <PeriodDocuments docs={periodDocs.data} current={d.number} />}
      </section>
    </div>
  );
}

function PeriodDocuments({ docs, current }: { docs: Doc[]; current: string | null }) {
  return (
    <Table
      label="Documents of this period"
      rows={docs}
      rowKey={(p) => p.id}
      columns={[
        {
          header: 'Number',
          mono: true,
          cell: (p) =>
            p.number === current ? (
              <span className="font-semibold">{p.number}</span>
            ) : (
              <Link to={`/invoices/${p.number}`} className="text-sky-700 hover:underline">
                {p.number}
              </Link>
            ),
        },
        { header: 'Type', cell: (p) => <StatusBadge status={p.type} /> },
        { header: 'Finalized (UTC)', mono: true, cell: (p) => (p.finalizedAt ? formatInstant(p.finalizedAt) : '') },
        {
          header: 'Amount',
          align: 'right',
          mono: true,
          cell: (p) => (p.type === 'ADJUSTMENT' ? formatSignedCents(p.totalMinor) : formatCents(p.totalMinor)),
        },
      ]}
      footer={
        <tr>
          <td className="px-4 py-2" colSpan={3}>
            Period total
          </td>
          <td className="px-4 py-2 text-right font-mono text-xs tabular-nums">
            {formatCents(sumCents(docs.map((p) => p.totalMinor)))}
          </td>
        </tr>
      }
    />
  );
}
