import { TestBed } from '@angular/core/testing';
import { UiFileUploadComponent } from './ui-file-upload.component';

describe('UiFileUploadComponent', () => {
  function make(accept: string, maxSizeMb = 1) {
    TestBed.configureTestingModule({ imports: [UiFileUploadComponent] });
    const f = TestBed.createComponent(UiFileUploadComponent);
    f.componentRef.setInput('accept', accept);
    f.componentRef.setInput('maxSizeMb', maxSizeMb);
    f.componentRef.setInput('multiple', true);
    f.detectChanges();
    return f;
  }

  it('accepts matching files and rejects wrong type / oversize', () => {
    const f = make('application/pdf,.kml');
    const ok: File[][] = [];
    const bad: string[] = [];
    f.componentInstance.files.subscribe((x) => ok.push(x));
    f.componentInstance.rejected.subscribe((x) => bad.push(...x.map((r) => r.reason)));
    const pdf = new File(['x'], 'report.pdf', { type: 'application/pdf' });
    const kml = new File(['x'], 'site.KML', { type: '' });
    const png = new File(['x'], 'photo.png', { type: 'image/png' });
    const big = new File([new Uint8Array(2 * 1024 * 1024)], 'big.pdf', { type: 'application/pdf' });
    f.componentInstance.handle([pdf, kml, png, big]);
    expect(ok[0].map((x) => x.name)).toEqual(['report.pdf', 'site.KML']);
    expect(bad).toEqual(['file type not allowed', 'larger than 1 MB']);
  });

  it('supports wildcard mime types', () => {
    const f = make('image/*');
    expect(f.componentInstance.validate(new File(['x'], 'a.jpg', { type: 'image/jpeg' }))).toBeNull();
  });
});
