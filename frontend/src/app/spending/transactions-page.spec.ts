import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ActivatedRoute, Router, convertToParamMap, provideRouter } from '@angular/router';
import { of } from 'rxjs';
import { TransactionsPage } from './transactions-page';
import { MonthTransaction } from './spending.service';

const ROWS: MonthTransaction[] = [
  {
    id: 41,
    date: '2026-11-07',
    amountMinor: -100_000,
    currency: 'PLN',
    merchantId: 5,
    merchant: 'Jan Testowy',
    account: 'Millennium',
    owner: 'Jan',
    categoryId: 14,
    internal: false,
    internalSource: null,
  },
  {
    id: 40,
    date: '2026-11-05',
    amountMinor: -4_520,
    currency: 'PLN',
    merchantId: null,
    merchant: null,
    account: 'Millennium',
    owner: 'Jan',
    categoryId: 14,
    internal: false,
    internalSource: null,
  },
];

async function settle(): Promise<void> {
  for (let i = 0; i < 5; i++) await new Promise((r) => setTimeout(r));
}

function text(el: HTMLElement): string {
  return el.textContent!.replace(/ /g, ' ').replace(/\s+/g, ' ');
}

describe('TransactionsPage', () => {
  async function open(params: Record<string, string>, rows = ROWS, total = rows.length) {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: ActivatedRoute, useValue: { queryParamMap: of(convertToParamMap(params)) } },
      ],
    });
    const http = TestBed.inject(HttpTestingController);
    const fixture = TestBed.createComponent(TransactionsPage);
    fixture.detectChanges();
    await settle();
    const req = http.expectOne((r) => r.url === '/api/spending/transactions');
    if (params['category']) {
      http
        .expectOne('/api/categories')
        .flush([{ id: 14, code: 'UNCATEGORIZED', name: 'Bez kategorii', kind: 'NONE' }]);
    }
    req.flush({ total, rows });
    await settle();
    fixture.detectChanges();
    return { http, fixture, req, el: fixture.nativeElement as HTMLElement };
  }

  it("lists a category's transactions of the month", async () => {
    const { el, req } = await open({ month: '2026-11', category: '14' });
    expect(req.request.params.get('month')).toBe('2026-11');
    expect(req.request.params.get('category')).toBe('14');
    const t = text(el);
    expect(t).toContain('Bez kategorii');
    expect(t).toContain('Listopad');
    expect(t).toContain('Jan Testowy');
    expect(t).toContain('−1 000,00 zł');
    expect(t).toContain('7.11.2026 · Millennium (Jan)');
    expect(t).toContain('Bez nazwy');
  });

  it('marks a transfer between our accounts and takes it off the list', async () => {
    const { el, http, fixture } = await open({ month: '2026-11', category: '14' });
    const mark = Array.from(el.querySelectorAll<HTMLButtonElement>('button.mark'))[0];
    expect(mark.textContent!.trim()).toBe('To przelew między naszymi kontami');
    mark.click();
    const put = http.expectOne('/api/transactions/41/internal');
    expect(put.request.method).toBe('PUT');
    expect(put.request.body).toEqual({ internal: true });
    put.flush(null);
    await settle();
    fixture.detectChanges();

    expect(text(el)).not.toContain('Jan Testowy');
    expect(text(el)).toContain('nie liczy się już do wpływów ani wydatków');
  });

  it('lists the transfers and lets one be unmarked', async () => {
    const transfer = { ...ROWS[0], internal: true, internalSource: 'ACCOUNT' as const };
    const { el, req, http } = await open({ month: '2026-11', internal: 'true' }, [transfer]);
    expect(req.request.params.get('internal')).toBe('true');
    expect(req.request.params.has('category')).toBe(false);
    expect(text(el)).toContain('Przelewy między naszymi kontami');
    const mark = el.querySelector<HTMLButtonElement>('button.mark')!;
    expect(mark.textContent!.trim()).toBe('To nie przelew między naszymi kontami');
    mark.click();
    expect(http.expectOne('/api/transactions/41/internal').request.body).toEqual({
      internal: false,
    });
  });

  it('says when the list is cut short', async () => {
    const { el } = await open({ month: '2026-11', category: '14' }, ROWS, 620);
    expect(text(el)).toContain('Pokazuję 2 najnowszych z 620');
  });

  it('steps one calendar month back, keeping the rest of the query', async () => {
    const { el } = await open({ month: '2026-01', internal: 'true' }, []);
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    el.querySelector<HTMLButtonElement>('button[aria-label="Poprzedni miesiąc"]')!.click();
    expect(navigate.mock.calls[0][1]).toMatchObject({
      queryParams: { month: '2025-12' },
      queryParamsHandling: 'merge',
    });
  });

  it('still lists the rows when the category names fail to load', async () => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        {
          provide: ActivatedRoute,
          useValue: { queryParamMap: of(convertToParamMap({ month: '2026-11', category: '14' })) },
        },
      ],
    });
    const http = TestBed.inject(HttpTestingController);
    const fixture = TestBed.createComponent(TransactionsPage);
    fixture.detectChanges();
    await settle();
    http.expectOne('/api/categories').flush({}, { status: 500, statusText: 'Error' });
    http.expectOne((r) => r.url === '/api/spending/transactions').flush({ total: 2, rows: ROWS });
    await settle();
    fixture.detectChanges();
    const t = text(fixture.nativeElement);
    expect(t).toContain('Transakcje');
    expect(t).toContain('Jan Testowy');
  });
});
