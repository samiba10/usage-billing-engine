import { fireEvent, render, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { ApiError } from '../api/client';
import type { Meter, PlanVersion } from '../api/types';
import { PriceEditor } from './PriceEditor';

const meters: Meter[] = [
  { code: 'api_calls', unit: 'call', aggregation: 'SUM' },
  { code: 'storage_gb', unit: 'GB', aggregation: 'MAX' },
];

function setup(props: Partial<Parameters<typeof PriceEditor>[0]> = {}) {
  const onSubmit = vi.fn().mockResolvedValue(undefined);
  render(<PriceEditor meters={meters} withEffectiveFrom submitLabel="Create version" onSubmit={onSubmit} onCancel={() => {}} {...props} />);
  return onSubmit;
}

async function fill(label: string, value: string, scope = screen.getByRole('group', { name: 'Price 1' })) {
  const input = within(scope).getByLabelText(label);
  await userEvent.clear(input);
  if (value) await userEvent.type(input, value);
}

async function tieredPro() {
  const price = screen.getByRole('group', { name: 'Price 1' });
  await userEvent.selectOptions(within(price).getByLabelText('Type'), 'TIERED');
  await userEvent.selectOptions(within(price).getByLabelText('Meter'), 'api_calls');
  await fill('Tier 1 to', '1000');
  await fill('Tier 1 unit price ($)', '0');
  await userEvent.click(within(price).getByRole('button', { name: 'Add tier' }));
  await fill('Tier 2 to', '10000');
  await fill('Tier 2 unit price ($)', '0.001');
  await userEvent.click(within(price).getByRole('button', { name: 'Add tier' }));
  await fill('Tier 3 unit price ($)', '0.0005');
}

describe('PriceEditor', () => {
  it('submits a tiered price in exact micro-dollars', async () => {
    const onSubmit = setup();
    await tieredPro();
    fireEvent.change(screen.getByLabelText('Effective from (UTC)'), { target: { value: '2027-03-01' } });

    await userEvent.click(screen.getByRole('button', { name: 'Create version' }));

    expect(onSubmit.mock.calls[0]?.[0]).toStrictEqual({
      effectiveFrom: '2027-03-01T00:00:00Z',
      prices: [
        {
          type: 'TIERED',
          meterCode: 'api_calls',
          tiers: [
            { fromQty: 0, toQty: 1000, unitPriceMicros: 0 },
            { fromQty: 1000, toQty: 10000, unitPriceMicros: 1000 },
            { fromQty: 10000, toQty: null, unitPriceMicros: 500 },
          ],
        },
      ],
    });
  });

  it('shows a gap between tiers before submit', async () => {
    const onSubmit = setup();
    await tieredPro();
    await fill('Tier 2 from', '1500');

    expect(screen.getByRole('alert')).toHaveTextContent('Price 1: tier 2 starts at 1,500 but tier 1 ends at 1,000');
    expect(screen.getByRole('button', { name: 'Create version' })).toBeDisabled();
    expect(onSubmit).not.toHaveBeenCalled();
  });

  it('shows a price the parser refuses', async () => {
    setup();
    await fill('Amount ($)', '1.2345678');

    expect(screen.getByRole('alert')).toHaveTextContent('Price 1, amount: At most 6 decimals');
  });

  it('builds flat, per-unit and package prices', async () => {
    const onSubmit = setup();
    await fill('Amount ($)', '49');
    await userEvent.click(screen.getByRole('button', { name: 'Add price' }));
    const second = screen.getByRole('group', { name: 'Price 2' });
    await userEvent.selectOptions(within(second).getByLabelText('Type'), 'PER_UNIT');
    await userEvent.selectOptions(within(second).getByLabelText('Meter'), 'storage_gb');
    await fill('Amount ($)', '0.29', second);
    await userEvent.click(screen.getByRole('button', { name: 'Add price' }));
    const third = screen.getByRole('group', { name: 'Price 3' });
    await userEvent.selectOptions(within(third).getByLabelText('Type'), 'PACKAGE');
    await userEvent.selectOptions(within(third).getByLabelText('Meter'), 'api_calls');
    await fill('Amount ($)', '5', third);
    await fill('Package size', '1,000', third);
    fireEvent.change(screen.getByLabelText('Effective from (UTC)'), { target: { value: '2027-03-01' } });

    await userEvent.click(screen.getByRole('button', { name: 'Create version' }));

    expect(onSubmit.mock.calls[0]?.[0]).toStrictEqual({
      effectiveFrom: '2027-03-01T00:00:00Z',
      prices: [
        { type: 'FLAT', amountMicros: 49_000_000 },
        { type: 'PER_UNIT', meterCode: 'storage_gb', amountMicros: 290_000 },
        { type: 'PACKAGE', meterCode: 'api_calls', amountMicros: 5_000_000, packageSize: 1000 },
      ],
    });
  });

  it('refuses two prices on one meter and a missing date', async () => {
    setup();
    const first = screen.getByRole('group', { name: 'Price 1' });
    await userEvent.selectOptions(within(first).getByLabelText('Type'), 'PER_UNIT');
    await fill('Amount ($)', '1');
    await userEvent.click(screen.getByRole('button', { name: 'Add price' }));
    const second = screen.getByRole('group', { name: 'Price 2' });
    await userEvent.selectOptions(within(second).getByLabelText('Type'), 'PER_UNIT');
    await fill('Amount ($)', '2', second);

    const problems = screen.getByRole('alert');
    expect(problems).toHaveTextContent('api_calls has more than one price');
    expect(problems).toHaveTextContent('Choose the date the version takes effect');
  });

  it('starts from the given prices (a correction) and sends no date', async () => {
    const prices: PlanVersion['prices'] = [
      { id: 1, type: 'FLAT', meterCode: null, amountMicros: 49_000_000, packageSize: 0, tiers: [] },
      {
        id: 2,
        type: 'VOLUME',
        meterCode: 'api_calls',
        amountMicros: 0,
        packageSize: 0,
        tiers: [
          { fromQty: 0, toQty: 1000, unitPriceMicros: 400, flatFeeMicros: 0 },
          { fromQty: 1000, toQty: null, unitPriceMicros: 300, flatFeeMicros: 2_500_000 },
        ],
      },
    ];
    const onSubmit = setup({ initial: prices, withEffectiveFrom: false, submitLabel: 'Save correction' });
    expect(within(screen.getByRole('group', { name: 'Price 1' })).getByLabelText('Amount ($)')).toHaveValue('49.00');
    expect(within(screen.getByRole('group', { name: 'Price 2' })).getByLabelText('Tier 1 unit price ($)')).toHaveValue('0.0004');
    expect(within(screen.getByRole('group', { name: 'Price 2' })).getByLabelText('Tier 1 flat fee ($)')).toHaveValue('');
    expect(within(screen.getByRole('group', { name: 'Price 2' })).getByLabelText('Tier 2 flat fee ($)')).toHaveValue('2.50');

    await fill('Amount ($)', '39');
    await userEvent.click(screen.getByRole('button', { name: 'Save correction' }));

    expect(onSubmit.mock.calls[0]?.[0]).toStrictEqual({
      prices: [
        { type: 'FLAT', amountMicros: 39_000_000 },
        {
          type: 'VOLUME',
          meterCode: 'api_calls',
          tiers: [
            { fromQty: 0, toQty: 1000, unitPriceMicros: 400 },
            { fromQty: 1000, toQty: null, unitPriceMicros: 300, flatFeeMicros: 2_500_000 },
          ],
        },
      ],
    });
  });

  it("shows the server's invalid_plan message", async () => {
    setup({ onSubmit: vi.fn().mockRejectedValue(new ApiError(400, 'invalid_plan', 'Meter api_calls is not active')) });
    await fill('Amount ($)', '49');
    fireEvent.change(screen.getByLabelText('Effective from (UTC)'), { target: { value: '2027-03-01' } });

    await userEvent.click(screen.getByRole('button', { name: 'Create version' }));

    expect(await screen.findByText('Meter api_calls is not active')).toBeInTheDocument();
    expect(screen.getByText('invalid_plan')).toBeInTheDocument();
  });
});
