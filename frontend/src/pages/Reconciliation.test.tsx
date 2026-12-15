import { screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { ApiError, fetchJson } from '../api/client';
import { fakeApi, renderPage } from '../test-utils';
import { row } from './fixtures';
import { Reconciliation } from './Reconciliation';

vi.mock('../api/client', async (importOriginal) => ({
  ...(await importOriginal<typeof import('../api/client')>()),
  fetchJson: vi.fn(),
}));

const rows = [
  row(41, 'api_calls', 16000, 15000, 'MISMATCH'),
  row(41, 'storage_gb', 12, 12, 'OK'),
  row(42, 'support_tickets', 3, 0, 'UNBILLED'),
];

describe('Reconciliation', () => {
  it('shows raw, billed and diff with a status badge, and a summary', async () => {
    vi.mocked(fetchJson).mockImplementation(fakeApi({ '/v1/reconciliation': rows }) as typeof fetchJson);
    renderPage(<Reconciliation />, '/reconciliation');

    const table = within(await screen.findByRole('table', { name: 'Reconciliation rows' }));
    const mismatch = table.getAllByRole('row')[1]!;
    expect(within(mismatch).getByText('16,000')).toBeInTheDocument();
    expect(within(mismatch).getByText('15,000')).toBeInTheDocument();
    expect(within(mismatch).getByText('+1,000')).toBeInTheDocument();
    expect(within(mismatch).getByText('MISMATCH')).toBeInTheDocument();
    expect(screen.getByText('1 mismatch · 1 unbilled · 1 ok')).toBeInTheDocument();
  });

  it('filters by status', async () => {
    vi.mocked(fetchJson).mockImplementation(fakeApi({ '/v1/reconciliation': rows }) as typeof fetchJson);
    renderPage(<Reconciliation />, '/reconciliation');
    await screen.findByRole('table', { name: 'Reconciliation rows' });

    await userEvent.selectOptions(screen.getByRole('combobox', { name: 'Status' }), 'OK');
    const table = within(screen.getByRole('table', { name: 'Reconciliation rows' }));
    expect(table.getAllByRole('row')).toHaveLength(1 + 1);
    expect(table.getByText('storage_gb')).toBeInTheDocument();
  });

  it('says "0 mismatches" when everything matches', async () => {
    vi.mocked(fetchJson).mockImplementation(fakeApi({ '/v1/reconciliation': [rows[1]] }) as typeof fetchJson);
    renderPage(<Reconciliation />, '/reconciliation');

    expect(await screen.findByText('0 mismatches · 0 unbilled · 1 ok')).toBeInTheDocument();
  });

  it('an admin can run it now and sees the new rows', async () => {
    vi.mocked(fetchJson).mockImplementation(
      fakeApi({ '/v1/reconciliation': [rows[0]], '/v1/reconciliation/run': [row(41, 'api_calls', 16000, 16000, 'OK')] }) as typeof fetchJson,
    );
    renderPage(<Reconciliation />, '/reconciliation', '/reconciliation', 'ADMIN');
    expect(await screen.findByText('1 mismatch · 0 unbilled · 0 ok')).toBeInTheDocument();

    await userEvent.click(screen.getByRole('button', { name: 'Run now' }));

    expect(await screen.findByText('0 mismatches · 0 unbilled · 1 ok')).toBeInTheDocument();
    expect(fetchJson).toHaveBeenCalledWith('/v1/reconciliation/run', { method: 'POST' });
  });

  it('a 403 shows "Admins only", not a crash', async () => {
    vi.mocked(fetchJson).mockImplementation(
      fakeApi({ '/v1/reconciliation': rows, '/v1/reconciliation/run': new ApiError(403, 'unknown', 'Request failed (403)') }) as typeof fetchJson,
    );
    // the button is for admins; a stale role (demoted while signed in) still gets a 403 from the API
    renderPage(<Reconciliation />, '/reconciliation', '/reconciliation', 'ADMIN');

    await userEvent.click(await screen.findByRole('button', { name: 'Run now' }));

    expect(await screen.findByRole('alert')).toHaveTextContent('Admins only');
    expect(screen.getByRole('table', { name: 'Reconciliation rows' })).toBeInTheDocument();
  });

  it('a viewer gets no run button', async () => {
    vi.mocked(fetchJson).mockImplementation(fakeApi({ '/v1/reconciliation': rows }) as typeof fetchJson);
    renderPage(<Reconciliation />, '/reconciliation');

    await screen.findByRole('table', { name: 'Reconciliation rows' });
    expect(screen.queryByRole('button', { name: 'Run now' })).not.toBeInTheDocument();
  });
});
