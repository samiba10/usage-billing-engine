import type { EventInput } from './usage.ts';

/** A non-2xx answer from the billing API, with its error code (`customer_exists`, ...). */
export class ApiError extends Error {
  readonly status: number;
  readonly code: string;

  constructor(status: number, code: string, message: string) {
    super(message);
    this.name = 'ApiError';
    this.status = status;
    this.code = code;
  }
}

export interface ApiConfig {
  baseUrl: string;
  adminUser: string;
  adminPassword: string;
  apiKey: string;
}

export type IngestStatus = 'ACCEPTED' | 'DUPLICATE' | 'CONFLICT' | 'REJECTED';
export interface IngestResult {
  eventId: string;
  status: IngestStatus;
  reason: string | null;
}
export interface CustomerRow {
  id: number;
  externalRef: string;
  name: string;
}
export interface SubscriptionRow {
  id: number;
  customerId: number;
  cancelledAt: string | null;
}
export interface PeriodRow {
  id: number;
  from: string;
  to: string;
  state: 'OPEN' | 'INVOICED';
}
export interface DocumentRow {
  number: string;
  type: 'INVOICE' | 'ADJUSTMENT';
  customerId: number;
  totalMinor: number;
}
export interface ReconRow {
  periodId: number;
  customerId: number;
  meterCode: string;
  status: 'OK' | 'MISMATCH' | 'UNBILLED';
}

/** The REST calls the simulator makes: admin calls with HTTP Basic, events with the seller API key. */
export class BillingApi {
  readonly #config: ApiConfig;
  readonly #basic: string;

  constructor(config: ApiConfig) {
    this.#config = config;
    this.#basic = `Basic ${Buffer.from(`${config.adminUser}:${config.adminPassword}`).toString('base64')}`;
  }

  async #call<T>(method: string, path: string, body?: unknown, ingestion = false): Promise<{ status: number; data: T }> {
    const headers: Record<string, string> = { Accept: 'application/json', 'X-Requested-With': 'XMLHttpRequest' };
    if (ingestion) headers['X-Api-Key'] = this.#config.apiKey;
    else headers.Authorization = this.#basic;
    if (body !== undefined) headers['Content-Type'] = 'application/json';
    const response = await fetch(this.#config.baseUrl + path, {
      method,
      headers,
      body: body === undefined ? undefined : JSON.stringify(body),
    });
    const text = await response.text();
    const data = text ? (JSON.parse(text) as unknown) : undefined;
    if (!response.ok) {
      const error = (data ?? {}) as { code?: string; message?: string };
      throw new ApiError(response.status, error.code ?? 'unknown', `${method} ${path}: ${response.status} ${error.message ?? text}`);
    }
    return { status: response.status, data: data as T };
  }

  /** Creates the resource, or returns false if it exists (409 with the given code). */
  async #createOrExists(path: string, body: unknown, existsCode: string): Promise<boolean> {
    try {
      await this.#call('POST', path, body);
      return true;
    } catch (e) {
      if (e instanceof ApiError && e.status === 409 && e.code === existsCode) return false;
      throw e;
    }
  }

  createMeter(meter: object): Promise<boolean> {
    return this.#createOrExists('/v1/meters', meter, 'meter_exists');
  }

  createPlan(code: string, name: string): Promise<boolean> {
    return this.#createOrExists('/v1/plans', { code, name }, 'plan_exists');
  }

  async createVersion(code: string, effectiveFrom: string, prices: object[]): Promise<void> {
    await this.#call('POST', `/v1/plans/${encodeURIComponent(code)}/versions`, { effectiveFrom, prices });
  }

  /** The customer's id: created now, or found by its external ref when it exists. */
  async customer(ref: string, name: string, known: Map<string, number>): Promise<{ id: number; created: boolean }> {
    try {
      const { data } = await this.#call<CustomerRow>('POST', '/v1/customers', { externalRef: ref, name });
      return { id: data.id, created: true };
    } catch (e) {
      if (!(e instanceof ApiError && e.code === 'customer_exists')) throw e;
      if (!known.has(ref)) {
        const { data } = await this.#call<CustomerRow[]>('GET', '/v1/customers');
        for (const c of data) known.set(c.externalRef, c.id);
      }
      const id = known.get(ref);
      if (id === undefined) throw e;
      return { id, created: false };
    }
  }

  /** Subscribes, or returns the customer's active subscription when there already is one. */
  async subscribe(customerId: number, planCode: string, startAt: string): Promise<{ id: number; created: boolean }> {
    try {
      const { data } = await this.#call<SubscriptionRow>('POST', `/v1/customers/${customerId}/subscriptions`, { planCode, startAt });
      return { id: data.id, created: true };
    } catch (e) {
      if (!(e instanceof ApiError && e.code === 'subscription_exists')) throw e;
      const { data } = await this.#call<{ subscriptions: SubscriptionRow[] }>('GET', `/v1/customers/${customerId}`);
      const active = data.subscriptions.find((s) => s.cancelledAt === null);
      if (!active) throw e;
      return { id: active.id, created: false };
    }
  }

  async changePlan(subscriptionId: number, planCode: string, effectiveAt: string): Promise<void> {
    await this.#call('POST', `/v1/subscriptions/${subscriptionId}/plan-changes`, { planCode, effectiveAt });
  }

  async sendEvents(events: EventInput[]): Promise<IngestResult[]> {
    const { data } = await this.#call<{ results: IngestResult[] }>('POST', '/v1/events', { events }, true);
    return data.results;
  }

  async periods(customerId: number): Promise<PeriodRow[]> {
    return (await this.#call<PeriodRow[]>('GET', `/v1/customers/${customerId}/periods`)).data;
  }

  async documents(customerId: number): Promise<DocumentRow[]> {
    return (await this.#call<DocumentRow[]>('GET', `/v1/invoices?customerId=${customerId}`)).data;
  }

  async rerateDue(): Promise<{ count: number; millis: number }> {
    return (await this.#call<{ count: number; millis: number }>('POST', '/v1/periods/rerate-due')).data;
  }

  async reconcile(): Promise<ReconRow[]> {
    return (await this.#call<ReconRow[]>('POST', '/v1/reconciliation/run')).data;
  }
}
