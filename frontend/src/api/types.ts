/** TS mirrors of the backend records the UI reads. Instants are ISO-8601 UTC strings; money is integer. */

export type Role = 'ADMIN' | 'VIEWER';

/** `GET /v1/me` */
export interface Me {
  username: string;
  role: Role;
}

/** `CustomerView` */
export interface Customer {
  id: number;
  externalRef: string;
  name: string;
}

/** `SegmentView`: `to` null = still open. */
export interface Segment {
  id: number;
  subscriptionId: number;
  planVersionId: number;
  from: string;
  to: string | null;
}

/** `SubscriptionView` */
export interface Subscription {
  id: number;
  customerId: number;
  anchorDay: number;
  startedAt: string;
  cancelledAt: string | null;
  segments: Segment[];
}

/** `GET /v1/customers/{id}` */
export interface CustomerDetails extends Customer {
  subscriptions: Subscription[];
}

export type PeriodState = 'OPEN' | 'INVOICED';

/** `PeriodRef` */
export interface PeriodRef {
  id: number;
  subscriptionId: number;
  customerId: number;
  from: string;
  to: string;
  state: PeriodState;
  finalizedAt: string | null;
}

/** `InvoiceLineView`: `meterCode` null = FLAT fee; amounts in cents. */
export interface InvoiceLine {
  segmentId: number;
  priceId: number;
  meterCode: string | null;
  quantity: number;
  amountMinor: number;
  explanation: string;
}

export type DocumentType = 'INVOICE' | 'ADJUSTMENT';

/** `InvoiceView`: the upcoming invoice has `id` 0 and null `number` / `finalizedAt`. */
export interface Invoice {
  id: number;
  number: string | null;
  type: DocumentType;
  periodId: number;
  customerId: number;
  periodFrom: string;
  periodTo: string;
  totalMinor: number;
  finalizedAt: string | null;
  inputsHash: string;
  lines: InvoiceLine[];
}

/** `UsageTotals`: per meter its SUM or MAX. */
export interface UsageTotals {
  byMeter: Record<string, number>;
  eventCount: number;
}

/** `PlanSummary` */
export interface PlanSummary {
  code: string;
  name: string;
  versions: number;
}

/** `PlanVersionView` (prices typed in Task 15). */
export interface PlanVersion {
  id: number;
  planCode: string;
  version: number;
  effectiveFrom: string;
  locked: boolean;
  correctedById: number | null;
  prices: unknown[];
}

export type ReconStatus = 'OK' | 'MISMATCH' | 'UNBILLED';

/** `ReconciliationRow`: `diff = rawQuantity - billedQuantity`. */
export interface ReconciliationRow {
  periodId: number;
  customerId: number;
  meterCode: string;
  rawQuantity: number;
  billedQuantity: number;
  diff: number;
  status: ReconStatus;
}

/** `JobRun` from the job triggers. */
export interface JobRun {
  count: number;
  millis: number;
}
