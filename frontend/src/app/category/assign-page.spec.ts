import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { AssignPage } from './assign-page';
import { Category, UncategorizedMerchant } from './category.service';

const CATEGORIES: Category[] = [
  { id: 1, code: 'GROCERIES', name: 'Spożywcze', kind: 'SPENDING' },
  { id: 13, code: 'INCOME', name: 'Wpływy', kind: 'INCOME' },
  { id: 14, code: 'UNCATEGORIZED', name: 'Bez kategorii', kind: 'NONE' },
];

const MERCHANTS: UncategorizedMerchant[] = [
  {
    id: 7,
    name: 'Sklep Testowy',
    count: 3,
    totalMinor: -12345,
    lastDate: '2026-11-04',
    example: 'SKLEP TESTOWY TESTOWO',
    suggestedCategoryId: 1,
  },
  {
    id: 8,
    name: 'Jan Testowy',
    count: 1,
    totalMinor: -30000,
    lastDate: '2026-11-03',
    example: null,
    suggestedCategoryId: null,
  },
];

async function settle(): Promise<void> {
  for (let i = 0; i < 5; i++) await new Promise((r) => setTimeout(r));
}

function buttons(el: HTMLElement): HTMLButtonElement[] {
  return Array.from(el.querySelectorAll('button'));
}

describe('AssignPage', () => {
  async function open(list = { total: 2, merchants: MERCHANTS }) {
    TestBed.configureTestingModule({
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    });
    const http = TestBed.inject(HttpTestingController);
    const fixture = TestBed.createComponent(AssignPage);
    fixture.detectChanges();
    await settle();
    http.expectOne('/api/categories').flush(CATEGORIES);
    http.expectOne('/api/merchants/uncategorized').flush(list);
    await settle();
    fixture.detectChanges();
    return { http, fixture, el: fixture.nativeElement as HTMLElement };
  }

  it('shows one merchant at a time and saves the tapped category', async () => {
    const { http, fixture, el } = await open();

    expect(el.textContent).toContain('1 z 2');
    expect(el.textContent).toContain('Sklep Testowy');
    expect(el.textContent).toContain('3 transakcje');
    expect(el.textContent!.replace(/\u00a0/g, ' ')).toContain('−123,45 zł');
    expect(el.textContent).toContain('SKLEP TESTOWY TESTOWO');
    const labels = buttons(el).map((b) => b.textContent?.trim());
    expect(labels).toContain('Spożywcze');
    expect(labels).not.toContain('Wpływy');
    expect(labels).not.toContain('Bez kategorii');
    // The suggestion is lit in navy, never applied by itself.
    const lit = el.querySelectorAll<HTMLButtonElement>('button.chip.suggested');
    expect(lit.length).toBe(1);
    expect(lit[0].textContent!.trim()).toBe('Spożywcze');
    expect(lit[0].getAttribute('aria-label')).toBe('Spożywcze (podpowiedź)');
    expect(el.textContent).toContain('Podpowiedź: Spożywcze');
    http.expectNone('/api/merchants/7/category');

    buttons(el)
      .find((b) => b.textContent?.includes('Spożywcze'))!
      .click();
    const put = http.expectOne('/api/merchants/7/category');
    expect(put.request.method).toBe('PUT');
    expect(put.request.body).toEqual({ categoryId: 1 });
    put.flush({ updated: 3 });
    await settle();
    fixture.detectChanges();

    expect(el.textContent).toContain('2 z 2');
    expect(el.textContent).toContain('Jan Testowy');
  });

  it('sets "Pomiń" apart below the categories and their note', async () => {
    const { el } = await open();
    const skip = buttons(el).find((b) => b.textContent?.trim() === 'Pomiń')!;
    const actions = el.querySelector('.actions')!;
    expect(actions.contains(skip)).toBe(true);
    expect(actions.querySelector('.chip')).toBeNull();
    const note = Array.from(el.querySelectorAll('p.hint')).find((p) =>
      p.textContent!.includes('Wybór zapamiętam'),
    )!;
    expect(note.compareDocumentPosition(actions) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
  });

  it('can skip a merchant and ends with a summary', async () => {
    const { fixture, el } = await open();

    buttons(el)
      .find((b) => b.textContent?.includes('Pomiń'))!
      .click();
    await settle();
    fixture.detectChanges();
    buttons(el)
      .find((b) => b.textContent?.includes('Pomiń'))!
      .click();
    fixture.detectChanges();

    await settle();
    fixture.detectChanges();

    expect(el.textContent).toContain('Na razie koniec');
    expect(el.textContent).toContain('Pominięci sprzedawcy: 2');
    expect(el.textContent).not.toContain('Wszystko przypisane');
  });

  it('says everything is assigned only when nothing is left', async () => {
    const { el } = await open({ total: 0, merchants: [] });
    expect(el.textContent).toContain('Wszystko przypisane');
  });

  it('fetches the next page when more merchants are waiting', async () => {
    const { http, fixture, el } = await open({ total: 3, merchants: [MERCHANTS[0]] });
    expect(el.textContent).toContain('1 z 3');

    buttons(el)
      .find((b) => b.textContent?.includes('Spożywcze'))!
      .click();
    http.expectOne('/api/merchants/7/category').flush({ updated: 3 });
    await settle();
    http
      .expectOne('/api/merchants/uncategorized')
      .flush({ total: 2, merchants: MERCHANTS.slice(1) });
    await settle();
    fixture.detectChanges();

    expect(el.textContent).toContain('2 z 3');
    expect(el.textContent).toContain('Jan Testowy');
  });

  it('asks the next page without the skipped merchants', async () => {
    const { http, fixture, el } = await open({ total: 3, merchants: [MERCHANTS[0]] });

    buttons(el)
      .find((b) => b.textContent?.includes('Pomiń'))!
      .click();
    await settle();
    http
      .expectOne('/api/merchants/uncategorized?exclude=7')
      .flush({ total: 3, merchants: MERCHANTS.slice(1) });
    await settle();
    fixture.detectChanges();

    expect(el.textContent).toContain('2 z 3');
    expect(el.textContent).toContain('Jan Testowy');
  });

  it('shows an error, not the end card, when the next page fails', async () => {
    const { http, fixture, el } = await open({ total: 3, merchants: [MERCHANTS[0]] });

    buttons(el)
      .find((b) => b.textContent?.includes('Spożywcze'))!
      .click();
    http.expectOne('/api/merchants/7/category').flush({ updated: 3 });
    await settle();
    http
      .expectOne('/api/merchants/uncategorized')
      .flush({}, { status: 502, statusText: 'Bad Gateway' });
    await settle();
    fixture.detectChanges();

    expect(el.textContent).toContain('Spróbuj ponownie');
    expect(el.textContent).not.toContain('Wszystko przypisane');
  });

  it('shows a load error with a retry, not an empty list', async () => {
    TestBed.configureTestingModule({
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    });
    const http = TestBed.inject(HttpTestingController);
    const fixture = TestBed.createComponent(AssignPage);
    fixture.detectChanges();
    await settle();
    http.expectOne('/api/categories').flush(CATEGORIES);
    http
      .expectOne('/api/merchants/uncategorized')
      .flush({}, { status: 500, statusText: 'Server Error' });
    await settle();
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;

    expect(el.textContent).toContain('Coś poszło nie tak');
    expect(el.textContent).toContain('Spróbuj ponownie');
    expect(el.textContent).not.toContain('Wszystko przypisane');
  });
});
