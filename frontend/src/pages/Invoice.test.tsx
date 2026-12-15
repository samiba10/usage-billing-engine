import { screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { fetchJson } from '../api/client';
import { fakeApi, renderPage } from '../test-utils';
import { credit, invoice, lateUsage } from './fixtures';
import { Invoice } from './Invoice';

vi.mock('../api/client', async (importOriginal) => ({
  ...(await importOriginal<typeof import('../api/client')>()),
  fetchJson: vi.fn(),
}));

const routes = {
  '/v1/invoices/INV-000001': invoice,
  '/v1/invoices/INV-000003': credit,
  '/v1/periods/41/documents': [invoice, lateUsage, credit],
};

function mockApi(extra: Record<string, unknown> = {}) {
  vi.mocked(fetchJson).mockImplementation(fakeApi({ ...routes, ...extra }) as typeof fetchJson);
}

describe('Invoice', () => {
  it('shows the lines with quantity, amount and how they were rated', async () => {
    mockApi();
    renderPage(<Invoice />, '/invoices/INV-000001', '/invoices/:number');

    expect(await screen.findByRole('heading', { name: 'INV-000001' })).toBeInTheDocument();
    const lines = within(screen.getByRole('table', { name: 'Lines' }));
    expect(lines.getByText('15,000')).toBeInTheDocument();
    expect(lines.getByText('$11.50')).toBeInTheDocument();
    expect(lines.getByText('0-999 x 1000 @ 0µ; 1000-9999 x 9000 @ 1000µ; 10000+ x 5000 @ 500µ')).toBeInTheDocument();
    expect(lines.getByText('$60.50')).toBeInTheDocument();
  });

  it("lists the period's documents with signed amounts and the period total", async () => {
    mockApi();
    renderPage(<Invoice />, '/invoices/INV-000001', '/invoices/:number');

    const docs = within(await screen.findByRole('table', { name: 'Documents of this period' }));
    expect(docs.getByRole('link', { name: 'INV-000002' })).toHaveAttribute('href', '/invoices/INV-000002');
    expect(docs.getByText('+$0.50')).toBeInTheDocument();
    expect(docs.getByRole('link', { name: 'INV-000003' })).toBeInTheDocument();
    expect(docs.getByText('-$0.60')).toBeInTheDocument();
    expect(docs.getByText('$60.40')).toBeInTheDocument(); // 6050 + 50 - 60
  });

  it('as admin, a re-rate that issues an adjustment opens it', async () => {
    mockApi({ '/v1/periods/41/rerate': credit });
    renderPage(<Invoice />, '/invoices/INV-000001', '/invoices/:number', 'ADMIN');

    await userEvent.click(await screen.findByRole('button', { name: 'Re-rate period' }));

    expect(await screen.findByRole('heading', { name: 'INV-000003' })).toBeInTheDocument();
    expect(fetchJson).toHaveBeenCalledWith('/v1/periods/41/rerate', { method: 'POST' });
  });

  it('as admin, a re-rate with nothing new says so', async () => {
    mockApi({ '/v1/periods/41/rerate': undefined });
    renderPage(<Invoice />, '/invoices/INV-000001', '/invoices/:number', 'ADMIN');

    await userEvent.click(await screen.findByRole('button', { name: 'Re-rate period' }));

    expect(await screen.findByRole('status')).toHaveTextContent('Nothing changed - no document issued');
    expect(screen.getByRole('heading', { name: 'INV-000001' })).toBeInTheDocument();
  });

  it('a viewer gets no re-rate button', async () => {
    mockApi();
    renderPage(<Invoice />, '/invoices/INV-000001', '/invoices/:number');

    await screen.findByRole('heading', { name: 'INV-000001' });
    expect(screen.queryByRole('button', { name: 'Re-rate period' })).not.toBeInTheDocument();
  });

  it('an adjustment says what it adjusts', async () => {
    mockApi({ '/v1/invoices/INV-000002': lateUsage });
    renderPage(<Invoice />, '/invoices/INV-000002', '/invoices/:number');

    expect(await screen.findByText('ADJUSTMENT')).toBeInTheDocument();
    expect(await screen.findByText(/^Adjusts/)).toHaveTextContent('Adjusts INV-000001');
  });

  it('an unknown number is an error', async () => {
    mockApi();
    renderPage(<Invoice />, '/invoices/INV-999999', '/invoices/:number');

    expect(await screen.findByRole('alert')).toHaveTextContent('not_mocked');
  });

});
