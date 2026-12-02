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
  },
  {
    id: 8,
    name: 'Jan Testowy',
    count: 1,
    totalMinor: -30000,
    lastDate: '2026-11-03',
    example: null,
  },
];

async function settle(): Promise<void> {
  for (let i = 0; i < 5; i++) await new Promise((r) => setTimeout(r));
}

function buttons(el: HTMLElement): HTMLButtonElement[] {
  return Array.from(el.querySelectorAll('button'));
}

describe('AssignPage', () => {
  async function open() {
    TestBed.configureTestingModule({
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    });
    const http = TestBed.inject(HttpTestingController);
    const fixture = TestBed.createComponent(AssignPage);
    fixture.detectChanges();
    await settle();
    http.expectOne('/api/categories').flush(CATEGORIES);
    http.expectOne('/api/merchants/uncategorized').flush(MERCHANTS);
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
    expect(labels).toContain('Wpływy');
    expect(labels).not.toContain('Bez kategorii');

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

  it('can skip a merchant and ends with a summary', async () => {
    const { fixture, el } = await open();

    buttons(el)
      .find((b) => b.textContent?.includes('Pomiń'))!
      .click();
    fixture.detectChanges();
    buttons(el)
      .find((b) => b.textContent?.includes('Pomiń'))!
      .click();
    fixture.detectChanges();

    expect(el.textContent).toContain('Wszystko przypisane');
    expect(el.textContent).toContain('Nie ma transakcji bez kategorii');
  });
});
