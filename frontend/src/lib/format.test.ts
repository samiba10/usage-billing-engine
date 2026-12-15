import { parseQuantity } from './format';

describe('parseQuantity', () => {
  it.each([
    ['0', 0],
    ['1000', 1000],
    [' 1,000 ', 1000],
    ['10,000,000', 10_000_000],
  ])('%j -> %d', (input, quantity) => {
    expect(parseQuantity(input)).toBe(quantity);
  });

  it.each(['', '-1', '1.5', '1,00', 'abc', '1e3'])('refuses %j', (input) => {
    expect(() => parseQuantity(input)).toThrow('Enter a whole number');
  });

  it('refuses quantities it cannot hold exactly', () => {
    expect(() => parseQuantity('9007199254740992')).toThrow('Too large');
  });
});
