import { fireEvent, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { fetchJson } from '../api/client';
import type { PlanVersion } from '../api/types';
import { fakeApi, renderPage } from '../test-utils';
import { Plan } from './Plan';
import { Plans } from './Plans';

vi.mock('../api/client', async (importOriginal) => ({
  ...(await importOriginal<typeof import('../api/client')>()),
  fetchJson: vi.fn(),
}));

const flat = { id: 1, type: 'FLAT' as const, meterCode: null, amountMicros: 49_000_000, packageSize: 0, tiers: [] };
const tiered = (top: number) => ({
  id: 2,
  type: 'TIERED' as const,
  meterCode: 'api_calls',
  amountMicros: 0,
  packageSize: 0,
  tiers: [
    { fromQty: 0, toQty: 1000, unitPriceMicros: 0, flatFeeMicros: 0 },
    { fromQty: 1000, toQty: 10000, unitPriceMicros: 1000, flatFeeMicros: 0 },
    { fromQty: 10000, toQty: null, unitPriceMicros: top, flatFeeMicros: 0 },
  ],
});
const versions: PlanVersion[] = [
  { id: 31, planCode: 'pro', version: 1, effectiveFrom: '2026-12-01T00:00:00Z', locked: true, correctedById: 33, prices: [flat, tiered(500)] },
  { id: 32, planCode: 'pro', version: 2, effectiveFrom: '2027-03-01T00:00:00Z', locked: false, correctedById: null, prices: [flat] },
  { id: 33, planCode: 'pro', version: 3, effectiveFrom: '2026-12-01T00:00:00Z', locked: true, correctedById: null, prices: [flat, tiered(400)] },
];

const routes = {
  '/v1/plans': [{ code: 'pro', name: 'Pro', versions: 3 }],
  '/v1/plans/pro/versions': versions,
  '/v1/meters': [{ code: 'api_calls', unit: 'call', aggregation: 'SUM' }],
  '/v1/segments?planVersionId=31': [
    { id: 21, subscriptionId: 11, customerId: 7, planVersionId: 31, from: '2026-12-01T00:00:00Z', to: '2027-01-10T00:00:00Z' },
  ],
  '/v1/segments?planVersionId=32': [],
  '/v1/segments?planVersionId=33': [
    { id: 22, subscriptionId: 12, customerId: 8, planVersionId: 33, from: '2027-01-10T00:00:00Z', to: null },
  ],
};

function mockApi(extra: Record<string, unknown> = {}) {
  vi.mocked(fetchJson).mockImplementation(fakeApi({ ...routes, ...extra }) as typeof fetchJson);
}

describe('Plans', () => {
  it('lists plans with their version count', async () => {
    mockApi();
    renderPage(<Plans />, '/plans');

    expect(await screen.findByRole('link', { name: 'pro' })).toHaveAttribute('href', '/plans/pro');
    expect(screen.getByText('Pro')).toBeInTheDocument();
    expect(screen.getByText('3')).toBeInTheDocument();
  });
});

describe('Plan', () => {
  it('lists versions newest first with effective date, lock and correction links', async () => {
    mockApi();
    renderPage(<Plan />, '/plans/pro', '/plans/:code');

    expect(await screen.findByRole('heading', { name: 'Pro' })).toBeInTheDocument();
    const headings = screen.getAllByRole('heading', { level: 2 }).map((h) => h.textContent);
    expect(headings).toEqual(['v3', 'v2', 'v1']);
    const v1 = screen.getByRole('region', { name: 'v1' });
    expect(within(v1).getByText(/effective 2026-12-01 00:00 UTC/)).toBeInTheDocument();
    expect(within(v1).getByText('LOCKED')).toBeInTheDocument();
    expect(within(v1).getByRole('link', { name: 'corrected by v3' })).toHaveAttribute('href', '#v3');
    expect(within(screen.getByRole('region', { name: 'v3' })).getByText('corrects v1')).toBeInTheDocument();
    expect(within(screen.getByRole('region', { name: 'v2' })).queryByText('LOCKED')).not.toBeInTheDocument();
  });

  it('shows prices and tiers in dollars', async () => {
    mockApi();
    renderPage(<Plan />, '/plans/pro', '/plans/:code');

    const v1 = await screen.findByRole('region', { name: 'v1' });
    expect(within(v1).getByText('$49.00 per period, prorated by the second')).toBeInTheDocument();
    expect(within(v1).getByText('[0, 1,000)')).toBeInTheDocument();
    expect(within(v1).getByText('$0.001')).toBeInTheDocument();
    expect(within(v1).getByText('[10,000, ∞)')).toBeInTheDocument();
    expect(within(v1).getByText('$0.0005')).toBeInTheDocument();
    expect(within(screen.getByRole('region', { name: 'v3' })).getByText('$0.0004')).toBeInTheDocument();
  });

  it('shows the subscriptions each version bills, with customer links', async () => {
    mockApi();
    renderPage(<Plan />, '/plans/pro', '/plans/:code');

    const v3 = await screen.findByRole('region', { name: 'v3' });
    expect(await within(v3).findByRole('link', { name: 'customer 8' })).toHaveAttribute('href', '/customers/8');
    expect(within(v3).getByText('1 segment, 1 open')).toBeInTheDocument();
    const v1 = screen.getByRole('region', { name: 'v1' });
    expect(await within(v1).findByRole('link', { name: 'customer 7' })).toBeInTheDocument();
    expect(await within(screen.getByRole('region', { name: 'v2' })).findByText('Not used by any subscription.')).toBeInTheDocument();
  });

  it('a viewer gets no new-version or correct buttons', async () => {
    mockApi();
    renderPage(<Plan />, '/plans/pro', '/plans/:code');

    await screen.findByRole('region', { name: 'v1' });
    expect(screen.queryByRole('button', { name: 'New version' })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /Correct/ })).not.toBeInTheDocument();
  });

  it('an admin corrects a locked version, starting from its prices', async () => {
    mockApi({ '/v1/plans/pro/versions/3/corrections': { ...versions[2], id: 34, version: 4 } });
    renderPage(<Plan />, '/plans/pro', '/plans/:code', 'ADMIN');

    // only locked, uncorrected versions can be corrected
    await screen.findByRole('region', { name: 'v1' });
    expect(screen.queryByRole('button', { name: 'Correct v1' })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Correct v2' })).not.toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: 'Correct v3' }));

    const amount = within(screen.getByRole('group', { name: 'Price 1' })).getByLabelText('Amount ($)');
    expect(amount).toHaveValue('49.00');
    await userEvent.clear(amount);
    await userEvent.type(amount, '39');
    await userEvent.click(screen.getByRole('button', { name: 'Save correction' }));

    expect(await screen.findByRole('status')).toHaveTextContent('v4 corrects v3');
    const [path, init] = vi.mocked(fetchJson).mock.calls.find(([p]) => p.endsWith('/corrections'))!;
    expect(path).toBe('/v1/plans/pro/versions/3/corrections');
    expect(JSON.parse(init!.body as string).prices[0]).toEqual({ type: 'FLAT', amountMicros: 39_000_000 });
  });

  it('an admin creates a new version from the latest prices', async () => {
    vi.mocked(fetchJson).mockImplementation((async (path: string, init?: RequestInit) => {
      if (path === '/v1/plans/pro/versions' && init?.method === 'POST') return { ...versions[1], id: 35, version: 4, effectiveFrom: '2027-04-01T00:00:00Z' };
      return fakeApi(routes)(path);
    }) as typeof fetchJson);
    renderPage(<Plan />, '/plans/pro', '/plans/:code', 'ADMIN');

    await userEvent.click(await screen.findByRole('button', { name: 'New version' }));
    fireEvent.change(screen.getByLabelText('Effective from (UTC)'), { target: { value: '2027-04-01' } });
    await userEvent.click(screen.getByRole('button', { name: 'Create version' }));

    expect(await screen.findByRole('status')).toHaveTextContent('Created v4, effective 2027-04-01 00:00 UTC');
    const [, init] = vi.mocked(fetchJson).mock.calls.find(([p, i]) => p === '/v1/plans/pro/versions' && i?.method === 'POST')!;
    expect(JSON.parse(init!.body as string)).toEqual({
      effectiveFrom: '2027-04-01T00:00:00Z',
      prices: [{ type: 'FLAT', amountMicros: 49_000_000 }],
    });
  });

  it('offers no new version while the versions reload after a save', async () => {
    let releaseReload: (v: PlanVersion[]) => void = () => {};
    let gets = 0;
    vi.mocked(fetchJson).mockImplementation((async (path: string) => {
      if (path.endsWith('/corrections')) return { ...versions[2], id: 34, version: 4 };
      if (path === '/v1/plans/pro/versions' && ++gets > 1) {
        return new Promise<PlanVersion[]>((resolve) => (releaseReload = resolve));
      }
      return fakeApi(routes)(path);
    }) as typeof fetchJson);
    renderPage(<Plan />, '/plans/pro', '/plans/:code', 'ADMIN');

    await userEvent.click(await screen.findByRole('button', { name: 'Correct v3' }));
    await userEvent.click(screen.getByRole('button', { name: 'Save correction' }));
    await screen.findByRole('status');
    expect(screen.queryByRole('button', { name: 'New version' })).not.toBeInTheDocument();

    releaseReload(versions);
    expect(await screen.findByRole('button', { name: 'New version' })).toBeInTheDocument();
  });
});
