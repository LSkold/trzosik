const NBSP = ' ';

/**
 * Formats grosze as "1 234,56 zł" (CLAUDE.md §10). Intl's pl-PL leaves
 * four-digit numbers ungrouped ("1234,56"), so grouping is done here, always,
 * with a non-breaking space. `decimals: false` drops the grosze: "1 000 zł".
 */
export function formatZl(minor: number, opts: { decimals?: boolean; sign?: boolean } = {}): string {
  const decimals = opts.decimals ?? true;
  const negative = minor < 0;
  const abs = Math.abs(minor);
  const zl = decimals ? Math.floor(abs / 100) : Math.round(abs / 100);
  const grouped = String(zl).replace(/\B(?=(\d{3})+(?!\d))/g, NBSP);
  const gr = decimals ? ',' + String(abs % 100).padStart(2, '0') : '';
  const sign = negative ? '−' : opts.sign && minor > 0 ? '+' : '';
  return `${sign}${grouped}${gr}${NBSP}zł`;
}

/** Like {@link formatZl}, but with the ISO currency code for anything other than PLN: "1 200,00 EUR". */
export function formatMoney(
  minor: number,
  currency: string,
  opts: { sign?: boolean } = {},
): string {
  const zl = formatZl(minor, opts);
  return currency === 'PLN' ? zl : zl.replace(/zł$/, currency);
}

/** "2026-11-03" → "3.11.2026" */
export function formatDate(iso: string): string {
  const [y, m, d] = iso.split('-');
  return `${Number(d)}.${m}.${y}`;
}
