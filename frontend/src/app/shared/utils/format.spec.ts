import { fileSize, formatStat, inr, lakhs } from './format';

describe('format utils', () => {
  it('uses Indian digit grouping', () => {
    expect(inr(1234567)).toBe('12,34,567');
  });
  it('formats lakh amounts as crore above 100 lakh', () => {
    expect(lakhs(1875)).toBe('\u20b9 18.75 Cr.');
    expect(lakhs(45.5)).toBe('\u20b9 45.5 L');
  });
  it('formats stat cards', () => {
    expect(formatStat(5000, 'area')).toBe('5,000 Ha.');
    expect(formatStat(42.5, 'percent')).toBe('42.5%');
    expect(formatStat(null, 'number')).toBe('-');
  });
  it('formats file sizes', () => {
    expect(fileSize(2 * 1024 * 1024)).toBe('2.0 MB');
  });
});
