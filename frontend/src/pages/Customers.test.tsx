import { screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { fetchJson } from '../api/client';
import { fakeApi, renderPage } from '../test-utils';
import { Customers } from './Customers';

vi.mock('../api/client', async (importOriginal) => ({
  ...(await importOriginal<typeof import('../api/client')>()),
  fetchJson: vi.fn(),
}));

const customers = [
  { id: 1, externalRef: 'acme-001', name: 'Acme Corp' },
  { id: 2, externalRef: 'globex-007', name: 'Globex' },
  { id: 3, externalRef: 'initech-042', name: 'Initech' },
];

describe('Customers', () => {
  beforeEach(() => {
    vi.mocked(fetchJson).mockImplementation(fakeApi({ '/v1/customers': customers }) as typeof fetchJson);
  });

  it('lists one row per customer with ref and name', async () => {
    renderPage(<Customers />, '/customers');

    expect(await screen.findByText('acme-001')).toBeInTheDocument();
    expect(screen.getByText('Globex')).toBeInTheDocument();
    expect(screen.getAllByRole('row')).toHaveLength(1 + 3); // header + customers
  });

  it('the filter narrows by ref or name', async () => {
    renderPage(<Customers />, '/customers');
    await screen.findByText('acme-001');

    await userEvent.type(screen.getByRole('searchbox', { name: 'Filter customers' }), 'GLOB');
    expect(screen.getAllByRole('row')).toHaveLength(1 + 1);
    expect(screen.getByText('globex-007')).toBeInTheDocument();

    await userEvent.clear(screen.getByRole('searchbox', { name: 'Filter customers' }));
    await userEvent.type(screen.getByRole('searchbox', { name: 'Filter customers' }), '042');
    expect(screen.getByText('Initech')).toBeInTheDocument();
    expect(screen.queryByText('Acme Corp')).not.toBeInTheDocument();
  });

  it('a row links to the customer page', async () => {
    renderPage(<Customers />, '/customers');

    const link = await screen.findByRole('link', { name: 'acme-001' });
    expect(link).toHaveAttribute('href', '/customers/1');
  });

  it('shows an API failure', async () => {
    vi.mocked(fetchJson).mockRejectedValue(new Error('Network down'));
    renderPage(<Customers />, '/customers');

    expect(await screen.findByRole('alert')).toHaveTextContent('Network down');
  });
});
