import { isApiEnvelope } from '../interceptors/api-response.interceptor';
import { translatable } from './bhashini-translator.service';

describe('translatable', () => {
  it('accepts words and sentences', () => {
    expect(translatable('Dashboard')).toBe(true);
    expect(translatable('Team Work & Reassignment')).toBe(true);
    expect(translatable('enumasha6408 - Odisha')).toBe(true);
  });

  it('skips numbers, codes, acronyms, usernames, e-mails and URLs', () => {
    for (const s of ['12', '55.6%', 'FC/CP/W/393280/2026', 'P1', 'FO', 'APO', 'enumasha6408', 'a@b.in', 'https://x.gov.in/a', 'x']) {
      expect(translatable(s)).toBe(false);
    }
  });
});

describe('isApiEnvelope', () => {
  it('recognises the backend ApiResponse', () => {
    expect(isApiEnvelope({ success: true, status: 200, message: 'Success', data: [], timestamp: 't' })).toBe(true);
  });

  it('ignores ordinary payloads', () => {
    expect(isApiEnvelope({ status: 'OPEN', success: true })).toBe(false);
    expect(isApiEnvelope([{ success: true, status: 1, timestamp: 't' }])).toBe(false);
    expect(isApiEnvelope(null)).toBe(false);
  });
});
