import { screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { ApiError, fetchJson } from '../api/client';
import type { ExplorerEvent } from '../api/types';
import { fakeApi, renderPage } from '../test-utils';
import { Events } from './Events';

vi.mock('../api/client', async (importOriginal) => ({
  ...(await importOriginal<typeof import('../api/client')>()),
  fetchJson: vi.fn(),
}));

const event = (over: Partial<ExplorerEvent>): ExplorerEvent => ({
  eventId: 'e',
  meterCode: 'api_calls',
  quantity: 1,
  occurredAt: '2027-01-20T10:00:00Z',
  receivedAt: '2027-01-31T00:00:00Z',
  duplicateCount: 0,
  late: false,
  unbilledReason: null,
  periodId: 41,
  ...over,
});

const all = [
  event({ eventId: 'a-late', quantity: 1000, occurredAt: '2027-01-25T00:00:00Z', receivedAt: '2027-02-05T00:00:00Z', late: true }),
  event({ eventId: 'a-ontime', quantity: 2000, duplicateCount: 2 }),
  event({ eventId: 'a-storage', meterCode: 'storage_gb', quantity: 300, unbilledReason: 'meter_not_priced' }),
  event({ eventId: 'b-before', quantity: 5, occurredAt: '2026-12-20T00:00:00Z', unbilledReason: 'no_subscription', periodId: null }),
];

const routes = {
  '/v1/customers': [
    { id: 7, externalRef: 'acme', name: 'Acme Corp' },
    { id: 8, externalRef: 'globex', name: 'Globex' },
  ],
  '/v1/explorer/events?customerId=7': all,
  '/v1/explorer/events?customerId=7&eventId=a-o': [all[1]],
  '/v1/explorer/events?customerId=8': new ApiError(404, 'customer_not_found', 'No customer 8'),
};

function rowOf(eventId: string) {
  return screen.getByRole('row', { name: new RegExp(`^${eventId} `) });
}

describe('Events', () => {
  beforeEach(() => {
    vi.mocked(fetchJson).mockImplementation(fakeApi(routes) as typeof fetchJson);
  });

  it('asks for a customer first and loads nothing until then', async () => {
    renderPage(<Events />, '/events');

    expect(await screen.findByRole('option', { name: 'acme · Acme Corp' })).toBeInTheDocument();
    expect(screen.getByText('Choose a customer to see their events.')).toBeInTheDocument();
    expect(vi.mocked(fetchJson).mock.calls.map(([p]) => p)).toEqual(['/v1/customers']);
  });

  it('searches by customer and shows each event with its flags', async () => {
    renderPage(<Events />, '/events');

    await userEvent.selectOptions(await screen.findByLabelText('Customer'), '7');
    await userEvent.click(screen.getByRole('button', { name: 'Search' }));

    const table = await screen.findByRole('table', { name: 'Events' });
    expect(within(table).getAllByRole('row').slice(1).map((r) => r.firstChild?.textContent)).toEqual([
      'a-late',
      'a-ontime',
      'a-storage',
      'b-before',
    ]);
    expect(within(rowOf('a-late')).getByText('Late')).toBeInTheDocument();
    expect(within(rowOf('a-late')).getByText('2027-02-05 00:00')).toBeInTheDocument();
    expect(within(rowOf('a-ontime')).getByText('Duplicate x2')).toBeInTheDocument();
    expect(within(rowOf('a-ontime')).getByText('2,000')).toBeInTheDocument();
    expect(within(rowOf('a-ontime')).queryByText('Late')).not.toBeInTheDocument();
    expect(within(rowOf('a-late')).queryByText(/Duplicate/)).not.toBeInTheDocument();
    expect(within(rowOf('a-late')).queryByText(/Unbilled/)).not.toBeInTheDocument();
    expect(within(rowOf('a-storage')).getByText('Unbilled: meter not priced')).toBeInTheDocument();
    expect(within(rowOf('b-before')).getByText('Unbilled: no subscription')).toBeInTheDocument();
    expect(within(rowOf('b-before')).getByText('none')).toBeInTheDocument();
    expect(within(rowOf('a-ontime')).getByText('41')).toBeInTheDocument();
    expect(screen.getByText('4 events · 1 late · 2 unbilled · 2 repeats counted')).toBeInTheDocument();
  });

  it('narrows by event id prefix, from a deep link', async () => {
    renderPage(<Events />, '/events?customerId=7&eventId=a-o', '/events');

    expect(await screen.findByText('a-ontime')).toBeInTheDocument();
    expect(screen.queryByText('a-late')).not.toBeInTheDocument();
    expect(screen.getByLabelText('Event id starts with')).toHaveValue('a-o');
    expect(screen.getByText('1 event · 0 late · 0 unbilled · 2 repeats counted')).toBeInTheDocument();
  });

  it('typing an event id prefix searches with it', async () => {
    renderPage(<Events />, '/events?customerId=7', '/events');
    await screen.findByText('a-late');

    await userEvent.type(screen.getByLabelText('Event id starts with'), 'a-o');
    await userEvent.click(screen.getByRole('button', { name: 'Search' }));

    expect(await screen.findByText('1 event · 0 late · 0 unbilled · 2 repeats counted')).toBeInTheDocument();
    expect(fetchJson).toHaveBeenCalledWith('/v1/explorer/events?customerId=7&eventId=a-o');
  });

  it('shows the API error', async () => {
    renderPage(<Events />, '/events?customerId=8', '/events');

    expect(await screen.findByRole('alert')).toHaveTextContent('No customer 8');
  });
});
