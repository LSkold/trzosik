import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { ImportPage } from './import-page';
import { ImportPreview } from './import.service';

const PREVIEW: ImportPreview = {
  token: 'tok',
  bank: 'Millennium',
  periodFrom: '2026-10-28',
  periodTo: '2026-11-04',
  rowCount: 7,
  repairedRows: 1,
  balanceCheck: 'OK',
  accounts: [
    {
      ref: 'a1',
      last4: '2222',
      known: false,
      label: 'Millennium',
      currency: 'PLN',
      rows: 2,
      incomeMinor: 30000,
      spendingMinor: 9999,
      duplicates: 0,
    },
  ],
  sample: [
    {
      accountRef: 'a1',
      date: '2026-11-04',
      amountMinor: -9999,
      currency: 'PLN',
      counterparty: 'APTEKA TESTOWA',
      description: '',
    },
  ],
};

async function settle(): Promise<void> {
  for (let i = 0; i < 5; i++) await new Promise((r) => setTimeout(r));
}

describe('ImportPage', () => {
  it('shows a preview and sends the new account name on confirm', async () => {
    TestBed.configureTestingModule({
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    });
    const http = TestBed.inject(HttpTestingController);
    const fixture = TestBed.createComponent(ImportPage);
    fixture.detectChanges();
    http.expectOne('/api/imports').flush([]);

    const input = fixture.nativeElement.querySelector('input[type=file]') as HTMLInputElement;
    const file = new File(['x'], 'wyciag.csv', { type: 'text/csv' });
    Object.defineProperty(input, 'files', { value: [file] });
    input.dispatchEvent(new Event('change'));
    await settle();
    const upload = http.expectOne({ method: 'POST', url: '/api/imports' });
    const sent = (upload.request.body as FormData).get('file') as File;
    expect(sent.name).toBe('wyciag.csv');
    expect(await sent.text()).toBe('x');
    upload.flush(PREVIEW);
    await settle();
    fixture.detectChanges();

    const text = fixture.nativeElement.textContent as string;
    expect(text).toContain('Millennium · 7 transakcji');
    expect(text).toContain('APTEKA TESTOWA');
    expect(text).toContain('−99,99 zł');

    const name = fixture.nativeElement.querySelector('input[type=text]') as HTMLInputElement;
    name.value = 'Konto wspólne';
    name.dispatchEvent(new Event('input'));
    (Array.from(fixture.nativeElement.querySelectorAll('button')) as HTMLButtonElement[])
      .find((b) => b.textContent?.includes('Importuj'))!
      .click();

    const confirm = http.expectOne('/api/imports/tok/confirm');
    expect(confirm.request.body).toEqual({ labels: { a1: 'Konto wspólne' } });
    confirm.flush({ batchId: 1, added: 7, duplicates: 0 });
    await settle();
    http.expectOne('/api/imports').flush([]);
    fixture.detectChanges();
    expect(fixture.nativeElement.textContent).toContain('Dodano 7 transakcji');
  });
});
