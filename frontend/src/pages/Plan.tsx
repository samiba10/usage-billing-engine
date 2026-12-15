import { useState } from 'react';
import { Link, useParams } from 'react-router';
import { fetchJson } from '../api/client';
import type { Meter, PlanSummary, PlanVersion, PriceView, VersionRequest, VersionUse } from '../api/types';
import { useApi } from '../api/useApi';
import { AdminOnly } from '../components/AdminOnly';
import { ErrorBox } from '../components/ErrorBox';
import { Notice } from '../components/Notice';
import { PriceEditor } from '../components/PriceEditor';
import { StatusBadge } from '../components/StatusBadge';
import { Table } from '../components/Table';
import { formatInstant, formatQuantity } from '../lib/format';
import { formatMicros } from '../lib/money';

type Editing = { kind: 'new'; from: PlanVersion | undefined } | { kind: 'correct'; version: PlanVersion };

const TYPE_LABEL: Record<PriceView['type'], string> = {
  FLAT: 'flat',
  PER_UNIT: 'per unit',
  TIERED: 'tiered (graduated)',
  VOLUME: 'volume',
  PACKAGE: 'package',
};

/**
 * The version a new one starts from: the latest effective date, and on a tie the highest number. A
 * correction keeps its version's date and always has a higher number, so it wins over what it corrects.
 */
function current(versions: PlanVersion[]): PlanVersion | undefined {
  return versions.reduce<PlanVersion | undefined>(
      (best, v) =>
        !best || v.effectiveFrom > best.effectiveFrom || (v.effectiveFrom === best.effectiveFrom && v.version > best.version)
          ? v
          : best,
      undefined,
    );
}

function PriceLine({ price, meters }: { price: PriceView; meters: Meter[] }) {
  const unit = meters.find((m) => m.code === price.meterCode)?.unit ?? 'unit';
  switch (price.type) {
    case 'FLAT':
      return <p>{`${formatMicros(price.amountMicros)} per period, prorated by the second`}</p>;
    case 'PER_UNIT':
      return (
        <p>
          <span className="font-mono text-xs">{price.meterCode}</span>: {`${formatMicros(price.amountMicros)} per ${unit}`}
        </p>
      );
    case 'PACKAGE':
      return (
        <p>
          <span className="font-mono text-xs">{price.meterCode}</span>:{' '}
          {`${formatMicros(price.amountMicros)} per block of ${formatQuantity(price.packageSize)} ${unit}, partial blocks round up`}
        </p>
      );
    default:
      return (
        <div className="space-y-1">
          <p>
            <span className="font-mono text-xs">{price.meterCode}</span>: {TYPE_LABEL[price.type]}, per {unit}
          </p>
          <Table
            label={`${price.meterCode} tiers`}
            rows={price.tiers}
            rowKey={(t) => t.fromQty}
            columns={[
              { header: 'Range', mono: true, cell: (t) => `[${formatQuantity(t.fromQty)}, ${t.toQty === null ? '∞' : formatQuantity(t.toQty)})` },
              { header: 'Unit price', align: 'right', mono: true, cell: (t) => formatMicros(t.unitPriceMicros) },
              { header: 'Tier fee', align: 'right', mono: true, cell: (t) => (t.flatFeeMicros === 0 ? '–' : formatMicros(t.flatFeeMicros)) },
            ]}
          />
        </div>
      );
  }
}

/** The segments billed on one version, with links to their customers. */
function VersionUses({ versionId }: { versionId: number }) {
  const { data, error } = useApi<VersionUse[]>(`/v1/segments?planVersionId=${versionId}`);
  if (error !== null) return <ErrorBox error={error} />;
  if (!data) return <p className="text-sm text-slate-500">Loading…</p>;
  if (data.length === 0) return <p className="text-sm text-slate-500">Not used by any subscription.</p>;
  const open = data.filter((s) => s.to === null).length;
  return (
    <div className="space-y-1">
      <p className="text-sm text-slate-600">{`${data.length} ${data.length === 1 ? 'segment' : 'segments'}, ${open} open`}</p>
      <Table
        label="Subscriptions on this version"
        rows={data}
        rowKey={(s) => s.id}
        columns={[
          {
            header: 'Customer',
            cell: (s) => (
              <Link to={`/customers/${s.customerId}`} className="text-sky-700 hover:underline">
                {`customer ${s.customerId}`}
              </Link>
            ),
          },
          { header: 'Subscription', align: 'right', mono: true, cell: (s) => s.subscriptionId },
          { header: 'From', mono: true, cell: (s) => formatInstant(s.from) },
          { header: 'To', mono: true, cell: (s) => (s.to === null ? 'open' : formatInstant(s.to)) },
        ]}
      />
    </div>
  );
}

export function Plan() {
  const { code = '' } = useParams();
  const plans = useApi<PlanSummary[]>('/v1/plans');
  const versions = useApi<PlanVersion[]>(`/v1/plans/${encodeURIComponent(code)}/versions`);
  const meters = useApi<Meter[]>('/v1/meters');
  const [editing, setEditing] = useState<Editing | null>(null);
  const [notice, setNotice] = useState<string | null>(null);

  const name = plans.data?.find((p) => p.code === code)?.name ?? code;
  const list = [...(versions.data ?? [])].sort((a, b) => b.version - a.version);
  const versionNo = (id: number | null) => list.find((v) => v.id === id)?.version;
  const base = `/v1/plans/${encodeURIComponent(code)}/versions`;
  // While versions reload (after a save), an editor would start from stale prices: wait for the new list.
  const canEdit = !editing && !versions.loading && versions.data !== undefined && meters.data !== undefined;

  async function save(body: VersionRequest) {
    if (!editing) return;
    if (editing.kind === 'new') {
      const created = await fetchJson<PlanVersion>(base, { method: 'POST', body: JSON.stringify(body) });
      setNotice(`Created v${created.version}, effective ${formatInstant(created.effectiveFrom)} UTC`);
    } else {
      const created = await fetchJson<PlanVersion>(`${base}/${editing.version.version}/corrections`, {
        method: 'POST',
        body: JSON.stringify(body),
      });
      setNotice(`v${created.version} corrects v${editing.version.version}. Run a re-rate to adjust invoiced periods.`);
    }
    setEditing(null);
    versions.reload();
  }

  return (
    <div className="space-y-6">
      <div className="flex items-end justify-between gap-4">
        <div>
          <p className="text-sm text-slate-500">
            <Link to="/plans" className="hover:underline">
              Plans
            </Link>{' '}
            / <span className="font-mono">{code}</span>
          </p>
          <h1 className="text-xl font-semibold">{name}</h1>
        </div>
        {canEdit && (
          <AdminOnly>
            <button
              type="button"
              onClick={() => {
                setNotice(null);
                setEditing({ kind: 'new', from: current(list) });
              }}
              className="rounded-md bg-slate-900 px-3 py-1.5 text-sm font-medium text-white hover:bg-slate-700"
            >
              New version
            </button>
          </AdminOnly>
        )}
      </div>

      {notice && <Notice>{notice}</Notice>}
      {versions.error !== null && <ErrorBox error={versions.error} />}
      {meters.error !== null && <ErrorBox error={meters.error} />}
      {versions.loading && !versions.data && <p className="text-sm text-slate-500">Loading…</p>}

      {editing && meters.data && (
        <section aria-label="Price editor" className="space-y-3 rounded-lg border border-sky-200 bg-sky-50/40 p-4">
          <h2 className="font-semibold">
            {editing.kind === 'new'
              ? `New version${editing.from ? `, starting from v${editing.from.version}'s prices` : ''}`
              : `Correct v${editing.version.version} (keeps its effective date)`}
          </h2>
          <PriceEditor
            meters={meters.data}
            initial={editing.kind === 'new' ? editing.from?.prices : editing.version.prices}
            withEffectiveFrom={editing.kind === 'new'}
            submitLabel={editing.kind === 'new' ? 'Create version' : 'Save correction'}
            onSubmit={save}
            onCancel={() => setEditing(null)}
          />
        </section>
      )}

      {versions.data && list.length === 0 && <p className="text-sm text-slate-500">This plan has no versions yet.</p>}
      {list.map((v) => {
        const replaces = list.find((o) => o.correctedById === v.id);
        return (
          <section key={v.id} id={`v${v.version}`} aria-labelledby={`v${v.version}-title`} className="space-y-3">
            <div className="flex flex-wrap items-center gap-3 border-b border-slate-200 pb-2">
              <h2 id={`v${v.version}-title`} className="font-mono text-lg font-semibold">
                {`v${v.version}`}
              </h2>
              <span className="text-sm text-slate-600">{`effective ${formatInstant(v.effectiveFrom)} UTC`}</span>
              {v.locked && <StatusBadge status="LOCKED" />}
              {v.correctedById !== null && (
                <a href={`#v${versionNo(v.correctedById)}`} className="text-sm text-amber-700 hover:underline">
                  {`corrected by v${versionNo(v.correctedById)}`}
                </a>
              )}
              {replaces && <span className="text-sm text-slate-600">{`corrects v${replaces.version}`}</span>}
              {canEdit && v.locked && v.correctedById === null && (
                <AdminOnly>
                  <button
                    type="button"
                    aria-label={`Correct v${v.version}`}
                    onClick={() => {
                      setNotice(null);
                      setEditing({ kind: 'correct', version: v });
                    }}
                    className="ml-auto rounded-md border border-slate-300 px-2 py-1 text-xs hover:bg-slate-50"
                  >
                    Correct prices
                  </button>
                </AdminOnly>
              )}
            </div>
            <div className="space-y-2 text-sm">
              {v.prices.length === 0 && <p className="text-slate-500">No prices.</p>}
              {v.prices.map((p) => (
                <PriceLine key={p.id} price={p} meters={meters.data ?? []} />
              ))}
            </div>
            <VersionUses versionId={v.id} />
          </section>
        );
      })}
      <p className="text-xs text-slate-500">
        Dates are UTC. A version applies from its date until the next one. Once a subscription uses it, it locks
        and changes only by a correction (ADR-4): billing follows the correction, and a re-rate issues
        adjustments for periods already invoiced.
      </p>
    </div>
  );
}
