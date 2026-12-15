const COLORS: Record<string, string> = {
  OPEN: 'bg-sky-50 text-sky-700 ring-sky-200',
  INVOICED: 'bg-slate-100 text-slate-700 ring-slate-200',
  INVOICE: 'bg-slate-100 text-slate-700 ring-slate-200',
  ADJUSTMENT: 'bg-amber-50 text-amber-800 ring-amber-200',
  OK: 'bg-emerald-50 text-emerald-700 ring-emerald-200',
  MISMATCH: 'bg-red-50 text-red-700 ring-red-200',
  UNBILLED: 'bg-amber-50 text-amber-800 ring-amber-200',
  CANCELLED: 'bg-slate-100 text-slate-500 ring-slate-200',
};

/** A state from the API (`OPEN`, `INVOICED`, `MISMATCH`, ...) as a small coloured label. */
export function StatusBadge({ status }: { status: string }) {
  const color = COLORS[status] ?? 'bg-slate-100 text-slate-700 ring-slate-200';
  return (
    <span className={`inline-block rounded px-2 py-0.5 font-mono text-xs font-medium ring-1 ring-inset ${color}`}>
      {status}
    </span>
  );
}
