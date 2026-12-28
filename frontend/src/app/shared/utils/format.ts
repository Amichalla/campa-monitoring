import { StatFormat } from '../../core/models/monitoring.models';

const IN = new Intl.NumberFormat('en-IN', { maximumFractionDigits: 0 });
const IN2 = new Intl.NumberFormat('en-IN', { maximumFractionDigits: 2 });

/** Indian digit grouping (12,34,567). */
export function inr(n: number | null | undefined, decimals = false): string {
  if (n == null || !isFinite(n)) return '-';
  return (decimals ? IN2 : IN).format(n);
}

/** Amount given in lakh rupees -> "Rs 18.75 Cr." / "Rs 45.2 L". */
export function lakhs(lakh: number | null | undefined): string {
  if (lakh == null || !isFinite(lakh)) return '-';
  if (Math.abs(lakh) >= 100) return `\u20b9 ${IN2.format(Math.round(lakh) / 100)} Cr.`;
  return `\u20b9 ${IN2.format(lakh)} L`;
}

/** Stat card value formatting used by the role dashboards. */
export function formatStat(value: number | null | undefined, format: StatFormat): string {
  if (value == null || !isFinite(value)) return '-';
  switch (format) {
    case 'inr-lakh':
      return lakhs(value);
    case 'area':
      return `${inr(value)} Ha.`;
    case 'percent':
      return `${IN2.format(value)}%`;
    default:
      return inr(value);
  }
}

export function fileSize(bytes: number | null | undefined): string {
  if (!bytes) return '-';
  if (bytes < 1024) return `${bytes} B`;
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(0)} KB`;
  return `${(bytes / 1024 / 1024).toFixed(1)} MB`;
}
