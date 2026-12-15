import type { ReactNode } from 'react';
import { useParams } from 'react-router';
import { ApiError } from '../api/client';
import type { CustomerDetails, Invoice, InvoiceLine, PeriodRef, Subscription, UsageTotals } from '../api/types';
import { useApi } from '../api/useApi';
import { useVersionLabels } from '../api/useVersionLabels';
import { ErrorBox } from '../components/ErrorBox';
import { StatusBadge } from '../components/StatusBadge';
import { Table } from '../components/Table';
import { formatInstant, formatQuantity } from '../lib/format';
import { formatCents } from '../lib/money';

function Section({ title, aside, children }: { title: string; aside?: ReactNode; children: ReactNode }) {
  return (
    <section className="space-y-3">
      <div className="flex items-baseline justify-between">
        <h2 className="text-base font-semibold">{title}</h2>
        {aside && <span className="text-sm text-slate-500">{aside}</span>}
      </div>
      {children}
    </section>
  );
}

export function Customer() {
  const { id } = useParams();
  const customer = useApi<CustomerDetails>(`/v1/customers/${id}`);
  const periods = useApi<PeriodRef[]>(`/v1/customers/${id}/periods`);
  const upcoming = useApi<Invoice>(`/v1/customers/${id}/invoices/upcoming`);
  const open = periods.data?.find((p) => p.state === 'OPEN');
  const usage = useApi<UsageTotals>(
    open ? `/v1/customers/${id}/usage?${new URLSearchParams({ from: open.from, to: open.to })}` : null,
  );
  const versionLabel = useVersionLabels();

  if (customer.error !== null) return <ErrorBox error={customer.error} />;
  if (!customer.data) return <p className="text-sm text-slate-500">Loading…</p>;
  const c = customer.data;

  return (
    <div className="space-y-8">
      <div>
        <h1 className="text-xl font-semibold">{c.name}</h1>
        <p className="font-mono text-sm text-slate-500">
          {c.externalRef} · id {c.id}
        </p>
      </div>

      <Section title="Subscriptions">
        {c.subscriptions.length === 0 && <p className="text-sm text-slate-500">No subscriptions.</p>}
        {c.subscriptions.map((s) => (
          <SubscriptionCard key={s.id} subscription={s} versionLabel={versionLabel} />
        ))}
      </Section>

      <Section
        title="Current period"
        aside={open && `${formatInstant(open.from)} → ${formatInstant(open.to)} UTC`}
      >
        {periods.error !== null && <ErrorBox error={periods.error} />}
        {periods.data && !open && (
          <p className="text-sm text-slate-500">Nothing is being metered: the subscription is cancelled or has not started.</p>
        )}
        {usage.error !== null && <ErrorBox error={usage.error} />}
        {usage.data && <UsageTable usage={usage.data} />}
      </Section>

      <Section title="Upcoming invoice" aside="if the period closed now, with the usage so far">
        <Upcoming state={upcoming} />
      </Section>

      <Section title="Billing periods">
        {periods.data && <PeriodsTable periods={periods.data} />}
      </Section>
    </div>
  );
}

function SubscriptionCard({ subscription: s, versionLabel }: { subscription: Subscription; versionLabel: (id: number) => string }) {
  return (
    <div className="space-y-2">
      <p className="text-sm text-slate-600">
        Subscription <span className="font-mono">{s.id}</span> · started {formatInstant(s.startedAt)} UTC · bills on day{' '}
        {s.anchorDay}
        {s.cancelledAt && (
          <>
            {' '}
            · <StatusBadge status="CANCELLED" /> {formatInstant(s.cancelledAt)} UTC
          </>
        )}
      </p>
      <Table
        label={`Segments of subscription ${s.id}`}
        rows={s.segments}
        rowKey={(g) => g.id}
        columns={[
          { header: 'Plan version', mono: true, cell: (g) => versionLabel(g.planVersionId) },
          { header: 'From (UTC)', mono: true, cell: (g) => formatInstant(g.from) },
          { header: 'To (UTC)', mono: true, cell: (g) => (g.to ? formatInstant(g.to) : <StatusBadge status="open" />) },
        ]}
      />
    </div>
  );
}

function UsageTable({ usage }: { usage: UsageTotals }) {
  const meters = Object.entries(usage.byMeter).sort(([a], [b]) => a.localeCompare(b));
  return (
    <>
      <Table
        label="Usage this period"
        rows={meters}
        rowKey={([meter]) => meter}
        empty="No usage in this period yet."
        columns={[
          { header: 'Meter', mono: true, cell: ([meter]) => meter },
          { header: 'Quantity (SUM or MAX)', align: 'right', mono: true, cell: ([, qty]) => formatQuantity(qty) },
        ]}
      />
      <p className="text-xs text-slate-500">{formatQuantity(usage.eventCount)} events</p>
    </>
  );
}

function Upcoming({ state }: { state: { data: Invoice | undefined; error: unknown; loading: boolean } }) {
  if (state.error instanceof ApiError && state.error.code === 'no_open_period') {
    return <p className="text-sm text-slate-500">No open billing period</p>;
  }
  if (state.error !== null) return <ErrorBox error={state.error} />;
  if (!state.data) return <p className="text-sm text-slate-500">Loading…</p>;
  return <LinesTable label="Upcoming invoice" lines={state.data.lines} totalMinor={state.data.totalMinor} />;
}

/** Document lines with the rating explanation, and the total. Reused by the invoice screens. */
export function LinesTable({ label, lines, totalMinor }: { label: string; lines: InvoiceLine[]; totalMinor: number }) {
  return (
    <Table
      label={label}
      rows={lines}
      rowKey={(l) => `${l.segmentId}-${l.priceId}-${l.meterCode ?? 'flat'}`}
      empty="No lines."
      columns={[
        { header: 'Charge', mono: true, cell: (l) => l.meterCode ?? 'flat fee' },
        { header: 'Quantity', align: 'right', mono: true, cell: (l) => (l.meterCode ? formatQuantity(l.quantity) : '') },
        { header: 'Amount', align: 'right', mono: true, cell: (l) => formatCents(l.amountMinor) },
        { header: 'How it was rated', mono: true, cell: (l) => <span className="text-slate-600">{l.explanation}</span> },
      ]}
      footer={
        <tr>
          <td className="px-4 py-2" colSpan={2}>
            Total
          </td>
          <td className="px-4 py-2 text-right font-mono text-xs tabular-nums">{formatCents(totalMinor)}</td>
          <td />
        </tr>
      }
    />
  );
}

function PeriodsTable({ periods }: { periods: PeriodRef[] }) {
  return (
    <Table
      label="Billing periods"
      rows={periods}
      rowKey={(p) => p.id}
      empty="No billing periods."
      columns={[
        { header: 'Period', mono: true, cell: (p) => p.id },
        { header: 'From (UTC)', mono: true, cell: (p) => formatInstant(p.from) },
        { header: 'To (UTC)', mono: true, cell: (p) => formatInstant(p.to) },
        { header: 'State', cell: (p) => <StatusBadge status={p.state} /> },
        { header: 'Finalized (UTC)', mono: true, cell: (p) => (p.finalizedAt ? formatInstant(p.finalizedAt) : '') },
      ]}
    />
  );
}
