import { formatDate, formatMoney, formatZl } from './money';

const nb = (s: string) => s.replace(/ /g, ' ');

describe('formatZl', () => {
  it('groups thousands, also for four digits', () => {
    expect(formatZl(123456)).toBe(nb('1 234,56 zł'));
    expect(formatZl(100000, { decimals: false })).toBe(nb('1 000 zł'));
    expect(formatZl(123456789)).toBe(nb('1 234 567,89 zł'));
  });

  it('shows small amounts and signs', () => {
    expect(formatZl(5)).toBe(nb('0,05 zł'));
    expect(formatZl(-4520)).toBe(nb('−45,20 zł'));
    expect(formatZl(100000, { decimals: false, sign: true })).toBe(nb('+1 000 zł'));
  });
});

describe('formatMoney', () => {
  it('shows zł for PLN and the code for other currencies', () => {
    expect(formatMoney(120000, 'PLN')).toBe(nb('1 200,00 zł'));
    expect(formatMoney(120000, 'EUR')).toBe(nb('1 200,00 EUR'));
  });
});

describe('formatDate', () => {
  it('uses the Polish day.month.year order', () => {
    expect(formatDate('2026-11-03')).toBe('3.11.2026');
  });
});
