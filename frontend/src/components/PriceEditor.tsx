import { useMemo, useState, type FormEvent } from 'react';
import type { Meter, PriceRequest, PriceType, PriceView, TierRequest, VersionRequest } from '../api/types';
import { formatQuantity, parseQuantity } from '../lib/format';
import { formatMicros, parseDollarsToMicros } from '../lib/money';
import { ErrorBox } from './ErrorBox';

const TYPES: { value: PriceType; label: string }[] = [
  { value: 'FLAT', label: 'Flat fee per period' },
  { value: 'PER_UNIT', label: 'Per unit' },
  { value: 'TIERED', label: 'Tiered (graduated)' },
  { value: 'VOLUME', label: 'Volume (all units at one tier)' },
  { value: 'PACKAGE', label: 'Package (per block)' },
];

const HAS_AMOUNT: PriceType[] = ['FLAT', 'PER_UNIT', 'PACKAGE'];
const HAS_TIERS: PriceType[] = ['TIERED', 'VOLUME'];

interface TierDraft {
  key: number;
  from: string;
  to: string;
  unitPrice: string;
  flatFee: string;
}

interface PriceDraft {
  key: number;
  type: PriceType;
  meterCode: string;
  amount: string;
  packageSize: string;
  tiers: TierDraft[];
}

let nextKey = 1;

/** Dollars as an admin would type them: `$0.0004` -> `0.0004`. */
function dollars(micros: number): string {
  return formatMicros(micros).replace('$', '');
}

function newTier(from = '0'): TierDraft {
  return { key: nextKey++, from, to: '', unitPrice: '', flatFee: '' };
}

function newPrice(meters: Meter[]): PriceDraft {
  return { key: nextKey++, type: 'FLAT', meterCode: meters[0]?.code ?? '', amount: '', packageSize: '', tiers: [newTier()] };
}

function draftOf(price: PriceView, meters: Meter[]): PriceDraft {
  return {
    key: nextKey++,
    type: price.type,
    meterCode: price.meterCode ?? meters[0]?.code ?? '',
    amount: HAS_AMOUNT.includes(price.type) ? dollars(price.amountMicros) : '',
    packageSize: price.type === 'PACKAGE' ? formatQuantity(price.packageSize) : '',
    tiers: HAS_TIERS.includes(price.type)
      ? price.tiers.map((t) => ({
          key: nextKey++,
          from: formatQuantity(t.fromQty),
          to: t.toQty === null ? '' : formatQuantity(t.toQty),
          unitPrice: dollars(t.unitPriceMicros),
          flatFee: t.flatFeeMicros === 0 ? '' : dollars(t.flatFeeMicros),
        }))
      : [newTier()],
  };
}

/**
 * Drafts -> the request body plus every problem found, phrased for the person typing. Mirrors the
 * server's `PlanValidator` so most mistakes show before submit; the server still has the last word.
 */
function build(drafts: PriceDraft[], effectiveDate: string | null): { body: VersionRequest; problems: string[] } {
  const problems: string[] = [];
  const parse = <T,>(where: string, fn: () => T): T | undefined => {
    try {
      return fn();
    } catch (error) {
      problems.push(`${where}: ${(error as Error).message}`);
      return undefined;
    }
  };

  if (effectiveDate !== null && !effectiveDate) problems.push('Choose the date the version takes effect');
  if (drafts.length === 0) problems.push('Add at least one price');

  const meterUses = new Map<string, number>();
  let flats = 0;
  const prices = drafts.map((d, i): PriceRequest => {
    const at = `Price ${i + 1}`;
    if (d.type === 'FLAT') {
      flats++;
      return { type: 'FLAT', amountMicros: parse(`${at}, amount`, () => parseDollarsToMicros(d.amount)) ?? 0 };
    }
    meterUses.set(d.meterCode, (meterUses.get(d.meterCode) ?? 0) + 1);
    if (d.type === 'PER_UNIT') {
      const amountMicros = parse(`${at}, amount`, () => parseDollarsToMicros(d.amount)) ?? 0;
      return { type: d.type, meterCode: d.meterCode, amountMicros };
    }
    if (d.type === 'PACKAGE') {
      const amountMicros = parse(`${at}, amount`, () => parseDollarsToMicros(d.amount)) ?? 0;
      const packageSize = parse(`${at}, package size`, () => parseQuantity(d.packageSize));
      if (packageSize === 0) problems.push(`${at}: package size must be more than 0`);
      return { type: d.type, meterCode: d.meterCode, amountMicros, packageSize: packageSize ?? 0 };
    }
    return { type: d.type, meterCode: d.meterCode, tiers: buildTiers(at, d.tiers, parse, problems) };
  });

  if (flats > 1) problems.push('Only one flat fee per version');
  for (const [meter, uses] of meterUses) {
    if (uses > 1) problems.push(`${meter} has more than one price`);
  }

  const body: VersionRequest = effectiveDate === null ? { prices } : { effectiveFrom: `${effectiveDate}T00:00:00Z`, prices };
  return { body, problems };
}

function buildTiers(
  at: string,
  drafts: TierDraft[],
  parse: <T>(where: string, fn: () => T) => T | undefined,
  problems: string[],
): TierRequest[] {
  if (drafts.length === 0) problems.push(`${at}: add at least one tier`);
  const tiers = drafts.map((t, j): TierRequest => {
    const where = `${at}, tier ${j + 1}`;
    const fromQty = parse(`${where} from`, () => parseQuantity(t.from)) ?? 0;
    const toQty = t.to.trim() === '' ? null : (parse(`${where} to`, () => parseQuantity(t.to)) ?? null);
    const unitPriceMicros = parse(`${where} unit price`, () => parseDollarsToMicros(t.unitPrice)) ?? 0;
    const flatFeeMicros = t.flatFee.trim() === '' ? 0 : (parse(`${where} flat fee`, () => parseDollarsToMicros(t.flatFee)) ?? 0);
    return flatFeeMicros === 0 ? { fromQty, toQty, unitPriceMicros } : { fromQty, toQty, unitPriceMicros, flatFeeMicros };
  });

  tiers.forEach((tier, j) => {
    const last = j === tiers.length - 1;
    if (j === 0 && tier.fromQty !== 0) problems.push(`${at}: tier 1 must start at 0`);
    if (tier.toQty === null && !last && drafts[j]?.to.trim() === '') {
      problems.push(`${at}: only the last tier can be open-ended (tier ${j + 1} has no end)`);
    }
    if (tier.toQty !== null && last) problems.push(`${at}: the last tier must be open-ended (leave "to" empty)`);
    if (tier.toQty !== null && tier.toQty <= tier.fromQty) {
      problems.push(`${at}: tier ${j + 1} must end after it starts`);
    }
    const prev = tiers[j - 1];
    if (prev?.toQty != null && prev.toQty !== tier.fromQty) {
      problems.push(
        `${at}: tier ${j + 1} starts at ${formatQuantity(tier.fromQty)} but tier ${j} ends at ${formatQuantity(prev.toQty)}`,
      );
    }
  });
  return tiers;
}

const input = 'w-full rounded-md border border-slate-300 px-2 py-1 text-sm';
const smallButton = 'rounded-md border border-slate-300 px-2 py-1 text-xs text-slate-700 hover:bg-slate-50';

interface Props {
  meters: Meter[];
  /** The prices to start from (a correction, or a new version based on the current one). */
  initial?: PriceView[];
  /** A new version needs its effective date; a correction keeps the corrected version's. */
  withEffectiveFrom: boolean;
  submitLabel: string;
  /** Sends the body; throws `ApiError` to show the server's answer. */
  onSubmit: (body: VersionRequest) => Promise<void>;
  onCancel: () => void;
}

/** Edits a version's prices in dollars and sends them as integer micro-dollars. */
export function PriceEditor({ meters, initial, withEffectiveFrom, submitLabel, onSubmit, onCancel }: Props) {
  const [drafts, setDrafts] = useState<PriceDraft[]>(() =>
    initial && initial.length > 0 ? initial.map((p) => draftOf(p, meters)) : [newPrice(meters)],
  );
  const [effectiveDate, setEffectiveDate] = useState('');
  const [dirty, setDirty] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<unknown>(null);

  const { body, problems } = useMemo(
    () => build(drafts, withEffectiveFrom ? effectiveDate : null),
    [drafts, effectiveDate, withEffectiveFrom],
  );

  const change = (next: PriceDraft[]) => {
    setDrafts(next);
    setDirty(true);
  };
  const updatePrice = (key: number, patch: Partial<PriceDraft>) =>
    change(drafts.map((d) => (d.key === key ? { ...d, ...patch } : d)));
  const updateTier = (price: PriceDraft, key: number, patch: Partial<TierDraft>) =>
    updatePrice(price.key, { tiers: price.tiers.map((t) => (t.key === key ? { ...t, ...patch } : t)) });

  async function submit(event: FormEvent) {
    event.preventDefault();
    setDirty(true);
    if (problems.length > 0) return;
    setBusy(true);
    setError(null);
    try {
      await onSubmit(body);
    } catch (e) {
      setError(e);
    } finally {
      setBusy(false);
    }
  }

  return (
    <form onSubmit={submit} className="space-y-4">
      {withEffectiveFrom && (
        <label className="block w-56 text-sm">
          <span className="mb-1 block font-medium text-slate-700">Effective from (UTC)</span>
          <input
            type="date"
            value={effectiveDate}
            onChange={(e) => {
              setEffectiveDate(e.target.value);
              setDirty(true);
            }}
            className={input}
          />
        </label>
      )}

      {drafts.map((d, i) => (
        <fieldset key={d.key} className="space-y-3 rounded-lg border border-slate-200 bg-white p-4">
          <legend className="px-1 text-sm font-semibold">Price {i + 1}</legend>
          <div className="flex flex-wrap items-end gap-3">
            <label className="text-sm">
              <span className="mb-1 block text-slate-600">Type</span>
              <select value={d.type} onChange={(e) => updatePrice(d.key, { type: e.target.value as PriceType })} className={input}>
                {TYPES.map((t) => (
                  <option key={t.value} value={t.value}>
                    {t.label}
                  </option>
                ))}
              </select>
            </label>
            {d.type !== 'FLAT' && (
              <label className="text-sm">
                <span className="mb-1 block text-slate-600">Meter</span>
                <select value={d.meterCode} onChange={(e) => updatePrice(d.key, { meterCode: e.target.value })} className={input}>
                  {meters.map((m) => (
                    <option key={m.code} value={m.code}>
                      {m.code} ({m.unit})
                    </option>
                  ))}
                </select>
              </label>
            )}
            {HAS_AMOUNT.includes(d.type) && (
              <label className="w-36 text-sm">
                <span className="mb-1 block text-slate-600">Amount ($)</span>
                <input inputMode="decimal" value={d.amount} onChange={(e) => updatePrice(d.key, { amount: e.target.value })} className={input} />
              </label>
            )}
            {d.type === 'PACKAGE' && (
              <label className="w-32 text-sm">
                <span className="mb-1 block text-slate-600">Package size</span>
                <input inputMode="numeric" value={d.packageSize} onChange={(e) => updatePrice(d.key, { packageSize: e.target.value })} className={input} />
              </label>
            )}
            <button type="button" onClick={() => change(drafts.filter((x) => x.key !== d.key))} className={`${smallButton} ml-auto`}>
              Remove price
            </button>
          </div>

          {HAS_TIERS.includes(d.type) && (
            <div className="space-y-2">
              {d.tiers.map((t, j) => (
                <div key={t.key} className="flex flex-wrap items-end gap-2">
                  {(
                    [
                      ['from', 'from', 'numeric'],
                      ['to', 'to', 'numeric'],
                      ['unitPrice', 'unit price ($)', 'decimal'],
                      ['flatFee', 'flat fee ($)', 'decimal'],
                    ] as const
                  ).map(([field, label, mode]) => (
                    <label key={field} className="w-32 text-xs">
                      <span className="mb-1 block text-slate-600">
                        Tier {j + 1} {label}
                      </span>
                      <input
                        inputMode={mode}
                        value={t[field]}
                        placeholder={field === 'to' ? '∞' : field === 'flatFee' ? '0' : undefined}
                        onChange={(e) => updateTier(d, t.key, { [field]: e.target.value })}
                        className={input}
                      />
                    </label>
                  ))}
                  <button
                    type="button"
                    aria-label={`Remove tier ${j + 1}`}
                    onClick={() => updatePrice(d.key, { tiers: d.tiers.filter((x) => x.key !== t.key) })}
                    className={smallButton}
                  >
                    ✕
                  </button>
                </div>
              ))}
              <button
                type="button"
                onClick={() => updatePrice(d.key, { tiers: [...d.tiers, newTier(d.tiers.at(-1)?.to ?? '')] })}
                className={smallButton}
              >
                Add tier
              </button>
              <p className="text-xs text-slate-500">Tiers are [from, to) in {meters.find((m) => m.code === d.meterCode)?.unit ?? 'units'}; leave the last tier's "to" empty.</p>
            </div>
          )}
        </fieldset>
      ))}

      <button type="button" onClick={() => change([...drafts, newPrice(meters)])} className={smallButton}>
        Add price
      </button>

      {dirty && problems.length > 0 && (
        <ul role="alert" className="list-disc space-y-1 rounded-md border border-amber-200 bg-amber-50 py-2 pl-8 pr-4 text-sm text-amber-900">
          {problems.map((p) => (
            <li key={p}>{p}</li>
          ))}
        </ul>
      )}
      {error !== null && <ErrorBox error={error} />}

      <div className="flex gap-2">
        <button
          type="submit"
          disabled={busy || (dirty && problems.length > 0)}
          className="rounded-md bg-slate-900 px-3 py-1.5 text-sm font-medium text-white hover:bg-slate-700 disabled:opacity-50"
        >
          {submitLabel}
        </button>
        <button type="button" onClick={onCancel} className="rounded-md border border-slate-300 px-3 py-1.5 text-sm">
          Cancel
        </button>
      </div>
    </form>
  );
}
