import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Router, provideRouter } from '@angular/router';
import { SpendingPage } from './spending-page';
import { Summary, monthGenitive, monthName } from './spending.service';

const NOVEMBER: Summary = {
  month: '2026-11',
  ownerUserId: null,
  incomeMinor: 400_000,
  spendingMinor: 133_500,
  leftMinor: 266_500,
  usedPercent: 33,
  categories: [
    { id: 14, code: 'UNCATEGORIZED', name: 'Bez kategorii', amountMinor: 103_000 },
    { id: 1, code: 'GROCERIES', name: 'Spożywcze', amountMinor: 25_000 },
    { id: 3, code: 'EATING_OUT', name: 'Restauracje', amountMinor: 5_500 },
  ],
  fact: {
    categoryId: 1,
    name: 'Spożywcze',
    currentMinor: 25_000,
    previousMinor: 10_000,
    percent: 150,
    previousMonth: '2026-10',
  },
  months: ['2026-11', '2026-10'],
  members: [
    { userId: 1, name: 'Jan' },
    { userId: 2, name: 'Ewa' },
  ],
};

async function settle(): Promise<void> {
  for (let i = 0; i < 5; i++) await new Promise((r) => setTimeout(r));
}

function text(el: HTMLElement): string {
  return el.textContent!.replace(/ /g, ' ').replace(/\s+/g, ' ');
}

describe('SpendingPage', () => {
  async function open(summary: Summary = NOVEMBER) {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([{ path: 'wydatki', component: SpendingPage }]),
        provideHttpClient(),
        provideHttpClientTesting(),
      ],
    });
    const http = TestBed.inject(HttpTestingController);
    const fixture = TestBed.createComponent(SpendingPage);
    fixture.detectChanges();
    await settle();
    http.expectOne((r) => r.url === '/api/spending/summary').flush(summary);
    await settle();
    fixture.detectChanges();
    return { http, fixture, el: fixture.nativeElement as HTMLElement };
  }

  it("shows what's left, income, spending and the share of income used", async () => {
    const { el } = await open();
    const t = text(el);
    expect(t).toContain('Listopad');
    expect(t).toContain('+2 665 zł');
    expect(el.querySelector('.left')!.classList).toContain('positive');
    expect(t).toContain('Wpływy4 000 zł');
    expect(t).toContain('Wydatki1 335 zł');
    expect(t).toContain('Wydane 33% wpływów');
  });

  it('shows the fact against the previous month', async () => {
    const { el } = await open();
    expect(text(el)).toContain('Spożywcze +150% względem października');
  });

  it('lists categories biggest first, the biggest in navy, each linking to its transactions', async () => {
    const { el } = await open();
    const rows = Array.from(el.querySelectorAll<HTMLAnchorElement>('.bar-row'));
    expect(rows.map((r) => r.querySelector('.name')!.textContent!.trim())).toEqual([
      'Bez kategorii',
      'Spożywcze',
      'Restauracje',
    ]);
    const bars = Array.from(el.querySelectorAll<HTMLElement>('.bar'));
    expect(bars[0].classList).toContain('top');
    expect(bars[1].classList).not.toContain('top');
    expect(bars[0].style.width).toBe('100%');
    expect(rows[1].getAttribute('href')).toBe('/wydatki/lista?month=2026-11&category=1');
    // "Bez kategorii" is there, so offer to assign.
    expect(el.querySelector('a[href="/przypisz"]')).not.toBeNull();
  });

  it('steps to an older month and filters by person through the URL', async () => {
    const { el, fixture } = await open();
    const router = TestBed.inject(Router);
    const navigate = vi.spyOn(router, 'navigate').mockResolvedValue(true);

    const prev = el.querySelector<HTMLButtonElement>('button[aria-label="Poprzedni miesiąc"]')!;
    const next = el.querySelector<HTMLButtonElement>('button[aria-label="Następny miesiąc"]')!;
    expect(next.disabled).toBe(true);
    prev.click();
    expect(navigate.mock.calls[0][1]!.queryParams).toEqual({ month: '2026-10', owner: null });

    const ewa = Array.from(el.querySelectorAll<HTMLButtonElement>('.chip')).find(
      (b) => b.textContent!.trim() === 'Ewa',
    )!;
    ewa.click();
    fixture.detectChanges();
    expect(navigate.mock.calls[1][1]!.queryParams).toEqual({ month: '2026-11', owner: 2 });
  });

  it('hides the person filter for a household of one', async () => {
    const { el } = await open({ ...NOVEMBER, members: [{ userId: 1, name: 'Jan' }] });
    expect(el.querySelector('.people')).toBeNull();
  });

  it('invites to import when there are no transactions yet', async () => {
    const { el } = await open({
      ...NOVEMBER,
      month: '2026-12',
      incomeMinor: 0,
      spendingMinor: 0,
      leftMinor: 0,
      usedPercent: null,
      categories: [],
      fact: null,
      months: [],
    });
    expect(text(el)).toContain('Nie ma jeszcze transakcji');
    expect(el.querySelector('a[href="/import"]')).not.toBeNull();
    expect(el.querySelector('.hero')).toBeNull();
  });

  it('offers a retry when loading fails', async () => {
    TestBed.configureTestingModule({
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    });
    const http = TestBed.inject(HttpTestingController);
    const fixture = TestBed.createComponent(SpendingPage);
    fixture.detectChanges();
    await settle();
    http
      .expectOne((r) => r.url === '/api/spending/summary')
      .flush({}, { status: 500, statusText: 'Error' });
    await settle();
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('[role="alert"]')).not.toBeNull();
    expect(text(el)).toContain('Spróbuj ponownie');
  });
});

describe('month names', () => {
  it('names months in Polish, with the year only when it differs', () => {
    expect(monthName('2026-11', 2026)).toBe('Listopad');
    expect(monthName('2025-12', 2026)).toBe('Grudzień 2025');
    expect(monthGenitive('2026-10')).toBe('października');
  });
});
