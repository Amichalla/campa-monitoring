import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ExportImportService, fileName, parseCsv, toDelimited } from './export-import.service';

describe('ExportImportService helpers', () => {
  it('round-trips CSV with quotes, commas and newlines', () => {
    const cols = [{ key: 'a', label: 'Name' }, { key: 'b', label: 'Note' }];
    const rows = [{ a: 'Leh, Ladakh', b: 'He said "ok"' }, { a: 'Dehradun', b: 'line1\nline2' }];
    const parsed = parseCsv(toDelimited(cols, rows));
    expect(parsed.headers).toEqual(['Name', 'Note']);
    expect(parsed.rows[0]).toEqual({ Name: 'Leh, Ladakh', Note: 'He said "ok"' });
    expect(parsed.rows[1]['Note']).toBe('line1\nline2');
  });

  it('strips BOM and blank lines', () => {
    expect(parseCsv('\ufeffx,y\r\n1,2\r\n\r\n').rows).toEqual([{ x: '1', y: '2' }]);
  });

  it('builds safe file names', () => {
    expect(fileName('State / UT report', 'pdf')).toMatch(/^State_UT_report_\d{4}-\d{2}-\d{2}\.pdf$/);
  });
});

describe('ExportImportService', () => {
  it('posts Excel export with pivot to the backend', async () => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    const svc = TestBed.inject(ExportImportService);
    const http = TestBed.inject(HttpTestingController);
    URL.createObjectURL = () => 'blob:x';
    URL.revokeObjectURL = () => undefined;
    const p = svc.excel({
      title: 'Packages',
      columns: [{ key: 'n', label: 'N' }],
      rows: [{ n: 1 }],
      pivot: { rows: ['n'], cols: [], values: [{ key: 'n', fn: 'count' }] },
    });
    const req = http.expectOne('/api/export/xlsx');
    expect(req.request.method).toBe('POST');
    expect(req.request.body.pivot.rows).toEqual(['n']);
    req.flush(new Blob(['x']));
    await p;
    http.verify();
  });
});
