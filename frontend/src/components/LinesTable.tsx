import type { InvoiceLine } from '../api/types';
import { formatQuantity } from '../lib/format';
import { formatCents } from '../lib/money';
import { Table } from './Table';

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
