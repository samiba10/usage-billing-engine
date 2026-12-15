import type { Invoice, ReconciliationRow } from '../api/types';

/** Documents of one period: invoice 6050¢, a late-usage adjustment +50¢, a correction credit -60¢. */
export function doc(number: string, type: Invoice['type'], totalMinor: number, overrides: Partial<Invoice> = {}): Invoice {
  return {
    id: Number(number.slice(4)),
    number,
    type,
    periodId: 41,
    customerId: 7,
    periodFrom: '2027-01-01T00:00:00Z',
    periodTo: '2027-02-01T00:00:00Z',
    totalMinor,
    finalizedAt: '2027-02-02T00:00:00Z',
    inputsHash: 'h',
    lines: [],
    ...overrides,
  };
}

export const invoice = doc('INV-000001', 'INVOICE', 6050, {
  lines: [
    { segmentId: 21, priceId: 1, meterCode: null, quantity: 2678400, amountMinor: 4900, explanation: '4900¢ x 2678400s / 2678400s' },
    {
      segmentId: 21,
      priceId: 2,
      meterCode: 'api_calls',
      quantity: 15000,
      amountMinor: 1150,
      explanation: '0-999 x 1000 @ 0µ; 1000-9999 x 9000 @ 1000µ; 10000+ x 5000 @ 500µ',
    },
  ],
});
export const lateUsage = doc('INV-000002', 'ADJUSTMENT', 50, { finalizedAt: '2027-02-05T00:00:00Z' });
export const credit = doc('INV-000003', 'ADJUSTMENT', -60, { finalizedAt: '2027-02-06T00:00:00Z' });

export function row(periodId: number, meterCode: string, raw: number, billed: number, status: ReconciliationRow['status']): ReconciliationRow {
  return { periodId, customerId: 7, meterCode, rawQuantity: raw, billedQuantity: billed, diff: raw - billed, status };
}
