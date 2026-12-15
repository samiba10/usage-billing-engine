import { formatCents, formatMicros, formatSignedCents, sumCents } from './money';

describe('formatCents', () => {
  it.each([
    [-60, '-$0.60'],
    [5, '$0.05'],
    [0, '$0.00'],
    [6050, '$60.50'],
    [100_000, '$1,000.00'],
    [123_456_789, '$1,234,567.89'],
    [-123_456_789, '-$1,234,567.89'],
    [Number.MAX_SAFE_INTEGER, '$90,071,992,547,409.91'],
  ])('%d cents -> %s', (cents, text) => {
    expect(formatCents(cents)).toBe(text);
  });

  it('refuses amounts it cannot show exactly', () => {
    expect(() => formatCents(2 ** 53)).toThrow(RangeError);
    expect(() => formatCents(0.5)).toThrow(RangeError);
    expect(() => formatCents(Number.NaN)).toThrow(RangeError);
  });
});

describe('formatMicros', () => {
  it.each([
    [400, '$0.0004'],
    [49_000_000, '$49.00'],
    [1_000, '$0.001'],
    [290_000, '$0.29'],
    [1, '$0.000001'],
    [0, '$0.00'],
    [1_234_567_890_000, '$1,234,567.89'],
    [-500, '-$0.0005'],
  ])('%d micros -> %s', (micros, text) => {
    expect(formatMicros(micros)).toBe(text);
  });

  it('refuses prices it cannot show exactly', () => {
    expect(() => formatMicros(2 ** 53)).toThrow(RangeError);
  });
});

describe('formatSignedCents and sumCents', () => {
  it('marks charges with + and credits with -', () => {
    expect(formatSignedCents(50)).toBe('+$0.50');
    expect(formatSignedCents(-60)).toBe('-$0.60');
    expect(formatSignedCents(0)).toBe('$0.00');
  });

  it('adds exactly and refuses to overflow', () => {
    expect(sumCents([6050, 50, -60])).toBe(6040);
    expect(sumCents([])).toBe(0);
    expect(() => sumCents([Number.MAX_SAFE_INTEGER, 1])).toThrow(RangeError);
  });
});
