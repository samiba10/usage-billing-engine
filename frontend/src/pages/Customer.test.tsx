import { screen, within } from '@testing-library/react';
import { ApiError, fetchJson } from '../api/client';
import { fakeApi, renderPage } from '../test-utils';
import { Customer } from './Customer';

vi.mock('../api/client', async (importOriginal) => ({
  ...(await importOriginal<typeof import('../api/client')>()),
  fetchJson: vi.fn(),
}));

const details = {
  id: 7,
  externalRef: 'acme-001',
  name: 'Acme Corp',
  subscriptions: [
    {
      id: 11,
      customerId: 7,
      anchorDay: 1,
      startedAt: '2027-01-01T00:00:00Z',
      cancelledAt: null,
      segments: [
        { id: 21, subscriptionId: 11, planVersionId: 31, from: '2027-01-01T00:00:00Z', to: '2027-02-10T00:00:00Z' },
        { id: 22, subscriptionId: 11, planVersionId: 32, from: '2027-02-10T00:00:00Z', to: null },
      ],
    },
  ],
};

const periods = [
  { id: 42, subscriptionId: 11, customerId: 7, from: '2027-02-01T00:00:00Z', to: '2027-03-01T00:00:00Z', state: 'OPEN', finalizedAt: null },
  { id: 41, subscriptionId: 11, customerId: 7, from: '2027-01-01T00:00:00Z', to: '2027-02-01T00:00:00Z', state: 'INVOICED', finalizedAt: '2027-02-02T00:00:00Z' },
];

const upcoming = {
  id: 0,
  number: null,
  type: 'INVOICE',
  periodId: 42,
  customerId: 7,
  periodFrom: '2027-02-01T00:00:00Z',
  periodTo: '2027-03-01T00:00:00Z',
  totalMinor: 6050,
  finalizedAt: null,
  inputsHash: 'abc',
  lines: [
    { segmentId: 22, priceId: 1, meterCode: null, quantity: 0, amountMinor: 4900, explanation: 'flat 4900¢ x 1/1 of the period' },
    {
      segmentId: 22,
      priceId: 2,
      meterCode: 'api_calls',
      quantity: 15000,
      amountMinor: 1150,
      explanation: '0-999 x 1000 @ 0µ; 1000-9999 x 9000 @ 1000µ; 10000+ x 5000 @ 500µ',
    },
  ],
};

const plans = [{ code: 'pro', name: 'Pro', versions: 2 }];
const versions = [
  { id: 31, planCode: 'pro', version: 1, effectiveFrom: '2026-12-01T00:00:00Z', locked: true, correctedById: null, prices: [] },
  { id: 32, planCode: 'pro', version: 2, effectiveFrom: '2027-02-01T00:00:00Z', locked: true, correctedById: null, prices: [] },
];

const usagePath = '/v1/customers/7/usage?from=2027-02-01T00%3A00%3A00Z&to=2027-03-01T00%3A00%3A00Z';

function mockApi(overrides: Record<string, unknown> = {}) {
  vi.mocked(fetchJson).mockImplementation(
    fakeApi({
      '/v1/customers/7': details,
      '/v1/customers/7/periods': periods,
      '/v1/customers/7/invoices/upcoming': upcoming,
      [usagePath]: { byMeter: { api_calls: 15000, storage_gb: 12 }, eventCount: 31 },
      '/v1/plans': plans,
      '/v1/plans/pro/versions': versions,
      ...overrides,
    }) as typeof fetchJson,
  );
}

describe('Customer', () => {
  it('shows the subscription with its segments', async () => {
    mockApi();
    renderPage(<Customer />, '/customers/7', '/customers/:id');

    expect(await screen.findByRole('heading', { name: 'Acme Corp' })).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'Raw events' })).toHaveAttribute('href', '/events?customerId=7');
    const segments = within(screen.getByRole('table', { name: 'Segments of subscription 11' }));
    const rows = segments.getAllByRole('row').slice(1);
    expect(rows).toHaveLength(2);
    expect(await within(rows[0]!).findByText('pro v1')).toBeInTheDocument();
    expect(within(rows[0]!).getByText('2027-01-01 00:00')).toBeInTheDocument();
    expect(within(rows[0]!).getByText('2027-02-10 00:00')).toBeInTheDocument();
    expect(within(rows[1]!).getByText('pro v2')).toBeInTheDocument();
    expect(within(rows[1]!).getByText('open')).toBeInTheDocument();
  });

  it('shows usage per meter over the open period', async () => {
    mockApi();
    renderPage(<Customer />, '/customers/7', '/customers/:id');

    const usage = within(await screen.findByRole('table', { name: 'Usage this period' }));
    expect(usage.getByText('api_calls')).toBeInTheDocument();
    expect(usage.getByText('15,000')).toBeInTheDocument();
    expect(usage.getByText('storage_gb')).toBeInTheDocument();
    expect(screen.getByText(/31 events/)).toBeInTheDocument();
  });

  it('shows the upcoming invoice with each line explained and the total', async () => {
    mockApi();
    renderPage(<Customer />, '/customers/7', '/customers/:id');

    const invoice = within(await screen.findByRole('table', { name: 'Upcoming invoice' }));
    expect(invoice.getByText('$49.00')).toBeInTheDocument();
    expect(invoice.getByText('$11.50')).toBeInTheDocument();
    expect(invoice.getByText('0-999 x 1000 @ 0µ; 1000-9999 x 9000 @ 1000µ; 10000+ x 5000 @ 500µ')).toBeInTheDocument();
    expect(invoice.getByText('$60.50')).toBeInTheDocument();
  });

  it('lists billing periods with their state', async () => {
    mockApi();
    renderPage(<Customer />, '/customers/7', '/customers/:id');

    const table = within(await screen.findByRole('table', { name: 'Billing periods' }));
    expect(table.getByText('OPEN')).toBeInTheDocument();
    expect(table.getByText('INVOICED')).toBeInTheDocument();
  });

  it('says so when there is no open billing period', async () => {
    mockApi({
      '/v1/customers/7/periods': [periods[1]],
      '/v1/customers/7/invoices/upcoming': new ApiError(404, 'no_open_period', 'Customer 7 has no open billing period'),
    });
    renderPage(<Customer />, '/customers/7', '/customers/:id');

    expect(await screen.findByText('No open billing period')).toBeInTheDocument();
    expect(screen.queryByRole('table', { name: 'Upcoming invoice' })).not.toBeInTheDocument();
  });

  it('shows an unknown customer as an error', async () => {
    mockApi({ '/v1/customers/7': new ApiError(404, 'customer_not_found', 'No customer 7') });
    renderPage(<Customer />, '/customers/7', '/customers/:id');

    expect(await screen.findByRole('alert')).toHaveTextContent('No customer 7');
  });
});
