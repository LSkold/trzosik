import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { App } from './app';
import { routes } from './app.routes';
import { AuthService } from './auth/auth';
import { Placeholder } from './placeholder';

describe('App', () => {
  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [App],
      providers: [provideRouter(routes), provideHttpClient(), provideHttpClientTesting()],
    }).compileComponents();
  });

  it('shows the brand, and the three tabs in Polish only once logged in', async () => {
    const fixture = TestBed.createComponent(App);
    await fixture.whenStable();
    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('.brand')?.getAttribute('aria-label')).toBe('Trzosik – pilnuje Waszej kasy');
    expect(el.querySelector('.brand svg.wordmark')).not.toBeNull();
    expect(el.querySelector('nav.tabs')).toBeNull();

    const http = TestBed.inject(HttpTestingController);
    const auth = TestBed.inject(AuthService);
    const loaded = auth.reload();
    http.expectOne('/api/auth/state').flush({ stage: 'AUTHENTICATED', noAccountsYet: false });
    await loaded;
    fixture.detectChanges();
    await fixture.whenStable();

    const tabs = Array.from(el.querySelectorAll('nav.tabs a')).map((a) => a.textContent?.trim());
    expect(tabs).toEqual(['Wydatki', 'Subskrypcje', 'Oszczędności']);
    expect(el.querySelector('a.account')).not.toBeNull();
  });
});

describe('Placeholder', () => {
  it('reports when the server is reachable', async () => {
    TestBed.configureTestingModule({
      imports: [Placeholder],
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    const fixture = TestBed.createComponent(Placeholder);
    fixture.componentRef.setInput('title', 'Wydatki');
    fixture.detectChanges();
    TestBed.inject(HttpTestingController)
      .expectOne('/api/status')
      .flush({ app: 'trzosik', version: 'abc123', database: true, schemaVersion: 1 });
    await fixture.whenStable();
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('Serwer działa');
  });
});
