import type { ReactNode } from 'react';

export interface Column<T> {
  header: string;
  cell: (row: T) => ReactNode;
  align?: 'right';
  /** Monospace, for ids, numbers and explanations. */
  mono?: boolean;
}

interface Props<T> {
  label: string;
  rows: T[];
  columns: Column<T>[];
  rowKey: (row: T) => string | number;
  empty?: string;
  footer?: ReactNode;
}

/** A plain data table; `label` names it for screen readers (and tests). */
export function Table<T>({ label, rows, columns, rowKey, empty = 'Nothing here yet.', footer }: Props<T>) {
  const align = (c: Column<T>) => (c.align === 'right' ? 'text-right' : 'text-left');
  return (
    <div className="overflow-x-auto rounded-lg border border-slate-200 bg-white">
      <table aria-label={label} className="min-w-full divide-y divide-slate-200 text-sm">
        <thead className="bg-slate-50">
          <tr>
            {columns.map((c) => (
              <th key={c.header} scope="col" className={`px-4 py-2 font-medium text-slate-600 ${align(c)}`}>
                {c.header}
              </th>
            ))}
          </tr>
        </thead>
        <tbody className="divide-y divide-slate-100">
          {rows.length === 0 ? (
            <tr>
              <td colSpan={columns.length} className="px-4 py-6 text-center text-slate-500">
                {empty}
              </td>
            </tr>
          ) : (
            rows.map((row) => (
              <tr key={rowKey(row)} className="hover:bg-slate-50">
                {columns.map((c) => (
                  <td
                    key={c.header}
                    className={`px-4 py-2 ${align(c)} ${c.mono ? 'font-mono text-xs tabular-nums' : ''}`}
                  >
                    {c.cell(row)}
                  </td>
                ))}
              </tr>
            ))
          )}
        </tbody>
        {footer && <tfoot className="border-t border-slate-200 bg-slate-50 font-medium">{footer}</tfoot>}
      </table>
    </div>
  );
}
