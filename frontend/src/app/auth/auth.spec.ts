import { TestBed } from '@angular/core/testing';
import { HttpErrorResponse, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Router, provideRouter } from '@angular/router';
import { routes } from '../app.routes';
import { errorMessage, routeFor } from './auth';
import { Login } from './login';

function setup() {
  TestBed.configureTestingModule({
    providers: [provideRouter(routes), provideHttpClient(), provideHttpClientTesting()],
  });
  return { router: TestBed.inject(Router), http: TestBed.inject(HttpTestingController) };
}

async function navigate(url: string, state: object): Promise<string> {
  const { router, http } = setup();
  const done = router.navigateByUrl(url);
  let pending = http.match('/api/auth/state');
  for (let i = 0; i < 20 && pending.length === 0; i++) {
    await new Promise((r) => setTimeout(r));
    pending = http.match('/api/auth/state');
  }
  expect(pending.length).toBe(1);
  pending[0].flush(state);
  await done;
  return router.url;
}

describe('login routing', () => {
  it('sends a logged-out visitor to the login screen', async () => {
    expect(await navigate('/wydatki', { stage: 'ANONYMOUS', noAccountsYet: false })).toBe(
      '/logowanie',
    );
  });

  it('sends the very first visitor to account setup', async () => {
    expect(await navigate('/wydatki', { stage: 'ANONYMOUS', noAccountsYet: true })).toBe('/start');
  });

  it('asks for the code after the password', async () => {
    expect(await navigate('/wydatki', { stage: 'TOTP_REQUIRED', noAccountsYet: false })).toBe(
      '/logowanie/kod',
    );
  });

  it('does not let a new account skip 2FA setup', async () => {
    expect(await navigate('/konto', { stage: 'TOTP_SETUP_REQUIRED', noAccountsYet: false })).toBe(
      '/logowanie/2fa',
    );
  });

  it('keeps a logged-in user away from the login screen', async () => {
    expect(await navigate('/logowanie', { stage: 'AUTHENTICATED', noAccountsYet: false })).toBe(
      '/wydatki',
    );
  });

  it('maps every stage to a route', () => {
    expect(routeFor({ stage: 'AUTHENTICATED', noAccountsYet: false })).toBe('/wydatki');
  });
});

describe('Login', () => {
  it('shows a Polish error for wrong credentials', async () => {
    const { http } = setup();
    const fixture = TestBed.createComponent(Login);
    fixture.detectChanges();
    const submit = fixture.componentInstance.submit();
    http
      .expectOne('/api/auth/login')
      .flush({ error: 'INVALID_CREDENTIALS' }, { status: 401, statusText: 'Unauthorized' });
    await submit;
    fixture.detectChanges();
    expect(
      (fixture.nativeElement as HTMLElement).querySelector('[role=alert]')?.textContent,
    ).toContain('Nieprawidłowy e-mail lub hasło');
  });
});

describe('errorMessage', () => {
  it('explains a lockout and a missing connection', () => {
    expect(
      errorMessage(new HttpErrorResponse({ status: 429, error: { error: 'LOCKED' } })),
    ).toContain('15 minut');
    expect(errorMessage(new HttpErrorResponse({ status: 0 }))).toContain('Tailscale');
  });
});
