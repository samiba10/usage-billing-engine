import { screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { fetchJson } from '../api/client';
import { fakeApi, renderPage } from '../test-utils';
import { credit, invoice, lateUsage } from './fixtures';
import { Invoices } from './Invoices';

vi.mock('../api/client', async (importOriginal) => ({
  ...(await importOriginal<typeof import('../api/client')>()),
  fetchJson: vi.fn(),
}));

const latest = [credit, lateUsage, invoice];

describe('Invoices', () => {
  beforeEach(() => {
    vi.mocked(fetchJson).mockImplementation(fakeApi({ '/v1/invoices?limit=200': latest }) as typeof fetchJson);
  });

  it('shows number, type, customer, period and total; a credit is negative', async () => {
    renderPage(<Invoices />, '/invoices');

    const table = within(await screen.findByRole('table', { name: 'Documents' }));
    const rows = table.getAllByRole('row').slice(1);
    expect(rows).toHaveLength(3);
    expect(within(rows[0]!).getByRole('link', { name: 'INV-000003' })).toHaveAttribute('href', '/invoices/INV-000003');
    expect(within(rows[0]!).getByText('ADJUSTMENT')).toBeInTheDocument();
    expect(within(rows[0]!).getByText('-$0.60')).toBeInTheDocument();
    expect(within(rows[0]!).getByRole('link', { name: '7' })).toHaveAttribute('href', '/customers/7');
    expect(within(rows[0]!).getByText('2027-01-01 → 2027-02-01')).toBeInTheDocument();
    expect(within(rows[2]!).getByText('INVOICE')).toBeInTheDocument();
    expect(within(rows[2]!).getByText('$60.50')).toBeInTheDocument();
  });

  it('filters by type', async () => {
    renderPage(<Invoices />, '/invoices');
    await screen.findByRole('table', { name: 'Documents' });

    await userEvent.selectOptions(screen.getByRole('combobox', { name: 'Type' }), 'ADJUSTMENT');
    expect(screen.getAllByRole('row')).toHaveLength(1 + 2);
    await userEvent.selectOptions(screen.getByRole('combobox', { name: 'Type' }), 'INVOICE');
    expect(screen.getAllByRole('row')).toHaveLength(1 + 1);
  });

  it('an admin can run the close job and the list reloads', async () => {
    const calls: string[] = [];
    vi.mocked(fetchJson).mockImplementation((async (path: string) => {
      calls.push(path);
      if (path === '/v1/periods/close-due') return { count: 2, millis: 37 };
      return latest;
    }) as typeof fetchJson);
    renderPage(<Invoices />, '/invoices', '/invoices', 'ADMIN');
    await screen.findByRole('table', { name: 'Documents' });

    await userEvent.click(screen.getByRole('button', { name: 'Close due periods' }));

    expect(await screen.findByRole('status')).toHaveTextContent('Closed 2 periods in 37 ms');
    expect(calls.filter((p) => p === '/v1/invoices?limit=200')).toHaveLength(2);
  });

  it('a viewer gets no admin buttons', async () => {
    renderPage(<Invoices />, '/invoices');
    await screen.findByRole('table', { name: 'Documents' });

    expect(screen.queryByRole('button', { name: 'Close due periods' })).not.toBeInTheDocument();
  });
});
