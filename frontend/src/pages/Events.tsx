import { useState, type FormEvent } from 'react';
import { useSearchParams } from 'react-router';
import type { Customer, ExplorerEvent, UnbilledReason } from '../api/types';
import { useApi } from '../api/useApi';
import { ErrorBox } from '../components/ErrorBox';
import { Table } from '../components/Table';
import { formatInstant, formatQuantity } from '../lib/format';

const UNBILLED: Record<UnbilledReason, string> = {
  no_subscription: 'Unbilled: no subscription',
  meter_not_priced: 'Unbilled: meter not priced',
};

function Flag({ label, tone, title }: { label: string; tone: 'amber' | 'red' | 'slate'; title: string }) {
  const color = {
    amber: 'bg-amber-50 text-amber-800 ring-amber-200',
    red: 'bg-red-50 text-red-700 ring-red-200',
    slate: 'bg-slate-100 text-slate-700 ring-slate-200',
  }[tone];
  return (
    <span title={title} className={`mr-1 inline-block rounded px-2 py-0.5 text-xs font-medium ring-1 ring-inset ${color}`}>
      {label}
    </span>
  );
}

function Flags({ e }: { e: ExplorerEvent }) {
  return (
    <>
      {e.duplicateCount > 0 && (
        <Flag
          label={`Duplicate x${e.duplicateCount}`}
          tone="slate"
          title="Sent again with the same payload; stored and billed once"
        />
      )}
      {e.late && <Flag label="Late" tone="amber" title="Arrived after its period was invoiced; billed by a re-rate" />}
      {e.unbilledReason && <Flag label={UNBILLED[e.unbilledReason]} tone="red" title="No price bills this event" />}
    </>
  );
}

function summary(events: ExplorerEvent[]): string {
  const late = events.filter((e) => e.late).length;
  const unbilled = events.filter((e) => e.unbilledReason !== null).length;
  const repeats = events.reduce((n, e) => n + e.duplicateCount, 0);
  const noun = events.length === 1 ? 'event' : 'events';
  return `${events.length} ${noun} · ${late} late · ${unbilled} unbilled · ${repeats} repeats counted`;
}

/** Search a customer's raw events and see how billing treats each one: duplicates, late, unbilled. */
export function Events() {
  const [params, setParams] = useSearchParams();
  const customerId = params.get('customerId') ?? '';
  const eventId = params.get('eventId') ?? '';
  const [draftCustomer, setDraftCustomer] = useState(customerId);
  const [draftEventId, setDraftEventId] = useState(eventId);

  const customers = useApi<Customer[]>('/v1/customers');
  const query = new URLSearchParams({ customerId });
  if (eventId) query.set('eventId', eventId);
  const events = useApi<ExplorerEvent[]>(customerId ? `/v1/explorer/events?${query.toString()}` : null);

  function search(e: FormEvent) {
    e.preventDefault();
    const next = new URLSearchParams();
    if (draftCustomer) next.set('customerId', draftCustomer);
    if (draftEventId.trim()) next.set('eventId', draftEventId.trim());
    setParams(next);
  }

  return (
    <div className="space-y-4">
      <div>
        <h1 className="text-xl font-semibold">Events</h1>
        <p className="text-sm text-slate-500">
          Raw usage as stored, newest first (up to 100). Flags are worked out when you look, never stored.
        </p>
      </div>

      <form onSubmit={search} className="flex flex-wrap items-end gap-3">
        <label className="text-sm">
          <span className="mb-1 block text-slate-600">Customer</span>
          <select
            value={draftCustomer}
            onChange={(e) => setDraftCustomer(e.target.value)}
            className="w-64 rounded-md border border-slate-300 px-2 py-1.5 text-sm"
          >
            <option value="">Choose…</option>
            {customers.data?.map((c) => (
              <option key={c.id} value={String(c.id)}>
                {`${c.externalRef} · ${c.name}`}
              </option>
            ))}
          </select>
        </label>
        <label className="text-sm">
          <span className="mb-1 block text-slate-600">Event id starts with</span>
          <input
            type="search"
            value={draftEventId}
            onChange={(e) => setDraftEventId(e.target.value)}
            className="w-56 rounded-md border border-slate-300 px-2 py-1.5 font-mono text-sm"
          />
        </label>
        <button
          type="submit"
          disabled={!draftCustomer}
          className="rounded-md bg-slate-900 px-3 py-1.5 text-sm font-medium text-white hover:bg-slate-700 disabled:opacity-50"
        >
          Search
        </button>
      </form>

      {customers.error !== null && <ErrorBox error={customers.error} />}
      {!customerId && <p className="text-sm text-slate-500">Choose a customer to see their events.</p>}
      {events.error !== null && <ErrorBox error={events.error} />}
      {events.loading && <p className="text-sm text-slate-500">Loading…</p>}
      {events.data && (
        <>
          <p className="text-sm text-slate-600">{summary(events.data)}</p>
          <Table
            label="Events"
            rows={events.data}
            rowKey={(e) => e.eventId}
            empty={eventId ? 'No event id starts with that.' : 'No events for this customer.'}
            columns={[
              { header: 'Event id', mono: true, cell: (e) => e.eventId },
              { header: 'Meter', mono: true, cell: (e) => e.meterCode },
              { header: 'Quantity', align: 'right', mono: true, cell: (e) => formatQuantity(e.quantity) },
              { header: 'Occurred (UTC)', mono: true, cell: (e) => formatInstant(e.occurredAt) },
              { header: 'Received (UTC)', mono: true, cell: (e) => formatInstant(e.receivedAt) },
              { header: 'Period', align: 'right', mono: true, cell: (e) => (e.periodId === null ? 'none' : e.periodId) },
              { header: 'Flags', cell: (e) => <Flags e={e} /> },
            ]}
          />
        </>
      )}
    </div>
  );
}
