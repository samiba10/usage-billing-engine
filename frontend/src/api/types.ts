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

export type PriceType = 'FLAT' | 'PER_UNIT' | 'TIERED' | 'VOLUME' | 'PACKAGE';

/** `TierView`: `[fromQty, toQty)`, `toQty` null = unbounded; prices in micro-dollars. */
export interface TierView {
  fromQty: number;
  toQty: number | null;
  unitPriceMicros: number;
  flatFeeMicros: number;
}

/** `PriceView`: `meterCode` null = FLAT; `amountMicros` / `packageSize` 0 where the type has none. */
export interface PriceView {
  id: number;
  type: PriceType;
  meterCode: string | null;
  amountMicros: number;
  packageSize: number;
  tiers: TierView[];
}

/** `PlanVersionView`: `locked` once billed; `correctedById` = the version that replaced it. */
export interface PlanVersion {
  id: number;
  planCode: string;
  version: number;
  effectiveFrom: string;
  locked: boolean;
  correctedById: number | null;
  prices: PriceView[];
}

/** `MeterView` */
export interface Meter {
  code: string;
  unit: string;
  aggregation: 'SUM' | 'MAX';
}

/** A row of `GET /v1/segments?planVersionId=`: a segment billed on that version, with its customer. */
export interface VersionUse extends Segment {
  customerId: number;
}

/** What `POST .../versions` and `.../corrections` take: prices in micros, no ids. */
export interface TierRequest {
  fromQty: number;
  toQty: number | null;
  unitPriceMicros: number;
  flatFeeMicros?: number;
}

export interface PriceRequest {
  type: PriceType;
  meterCode?: string;
  amountMicros?: number;
  packageSize?: number;
  tiers?: TierRequest[];
}

export interface VersionRequest {
  effectiveFrom?: string;
  prices: PriceRequest[];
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

export type UnbilledReason = 'no_subscription' | 'meter_not_priced';

/** `ExplorerEvent`: a stored event with flags derived when read; `periodId` null = no period contains it. */
export interface ExplorerEvent {
  eventId: string;
  meterCode: string;
  quantity: number;
  occurredAt: string;
  receivedAt: string;
  duplicateCount: number;
  late: boolean;
  unbilledReason: UnbilledReason | null;
  periodId: number | null;
}
