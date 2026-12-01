import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { Injectable, computed, inject, signal } from '@angular/core';
import { firstValueFrom } from 'rxjs';

export type AuthStage = 'ANONYMOUS' | 'TOTP_REQUIRED' | 'TOTP_SETUP_REQUIRED' | 'AUTHENTICATED';

export interface AuthState {
  stage: AuthStage;
  noAccountsYet: boolean;
}

export interface TotpSetup {
  secret: string;
  otpauthUri: string;
}

export interface Me {
  displayName: string;
  email: string;
  householdName: string;
}

/** Login state for the whole app. The server decides; this only mirrors it. */
@Injectable({ providedIn: 'root' })
export class AuthService {
  private readonly http = inject(HttpClient);
  private readonly _state = signal<AuthState | null>(null);

  readonly state = this._state.asReadonly();
  readonly loggedIn = computed(() => this._state()?.stage === 'AUTHENTICATED');

  /** Loads the state once (also gets the XSRF-TOKEN cookie). */
  async ensureLoaded(): Promise<AuthState> {
    return this._state() ?? this.reload();
  }

  async reload(): Promise<AuthState> {
    const state = await firstValueFrom(this.http.get<AuthState>('/api/auth/state'));
    this._state.set(state);
    return state;
  }

  async login(email: string, password: string): Promise<AuthStage> {
    return this.apply(
      await firstValueFrom(this.http.post<AuthState>('/api/auth/login', { email, password })),
    );
  }

  async verifyCode(code: string): Promise<AuthStage> {
    return this.apply(await firstValueFrom(this.http.post<AuthState>('/api/auth/totp', { code })));
  }

  startTotpSetup(): Promise<TotpSetup> {
    return firstValueFrom(this.http.post<TotpSetup>('/api/auth/totp/setup', {}));
  }

  async confirmTotpSetup(code: string): Promise<string[]> {
    const res = await firstValueFrom(
      this.http.post<{ stage: AuthStage; recoveryCodes: string[] }>('/api/auth/totp/confirm', {
        code,
      }),
    );
    this.apply({ stage: res.stage, noAccountsYet: false });
    return res.recoveryCodes;
  }

  async setUp(body: {
    householdName: string;
    displayName: string;
    email: string;
    password: string;
  }): Promise<void> {
    await firstValueFrom(this.http.post('/api/setup', body));
    this.apply({ stage: 'TOTP_SETUP_REQUIRED', noAccountsYet: false });
  }

  inviteInfo(token: string): Promise<{ householdName: string }> {
    return firstValueFrom(
      this.http.get<{ householdName: string }>(`/api/invites/${encodeURIComponent(token)}`),
    );
  }

  async acceptInvite(body: {
    token: string;
    displayName: string;
    email: string;
    password: string;
  }): Promise<void> {
    await firstValueFrom(this.http.post('/api/invites/accept', body));
    this.apply({ stage: 'TOTP_SETUP_REQUIRED', noAccountsYet: false });
  }

  me(): Promise<Me> {
    return firstValueFrom(this.http.get<Me>('/api/me'));
  }

  async createInvite(): Promise<string> {
    const res = await firstValueFrom(
      this.http.post<{ token: string }>('/api/household/invites', {}),
    );
    return res.token;
  }

  async logout(): Promise<void> {
    try {
      await firstValueFrom(this.http.post('/api/auth/logout', {}));
    } finally {
      this.markLoggedOut();
    }
  }

  markLoggedOut(): void {
    this._state.set({ stage: 'ANONYMOUS', noAccountsYet: false });
  }

  private apply(state: AuthState): AuthStage {
    this._state.set(state);
    return state.stage;
  }
}

/** Where each stage lives. */
export function routeFor(state: AuthState): string {
  switch (state.stage) {
    case 'AUTHENTICATED':
      return '/wydatki';
    case 'TOTP_REQUIRED':
      return '/logowanie/kod';
    case 'TOTP_SETUP_REQUIRED':
      return '/logowanie/2fa';
    default:
      return state.noAccountsYet ? '/start' : '/logowanie';
  }
}

const MESSAGES: Record<string, string> = {
  INVALID_CREDENTIALS: 'Nieprawidłowy e-mail lub hasło.',
  INVALID_CODE: 'Ten kod nie pasuje. Wpisz aktualny kod z aplikacji.',
  LOCKED: 'Za dużo nieudanych prób. Spróbuj ponownie za 15 minut.',
  EMAIL_TAKEN: 'Konto z tym adresem już istnieje.',
  WEAK_PASSWORD: 'Hasło musi mieć co najmniej 12 znaków.',
  PASSWORD_TOO_LONG: 'Hasło jest za długie.',
  INVALID_INPUT: 'Sprawdź, czy wszystkie pola są poprawnie wypełnione.',
  SETUP_DONE: 'Konto zostało już założone. Zaloguj się.',
  INVITE_INVALID: 'To zaproszenie wygasło albo zostało już użyte.',
  EMPTY_FILE: 'Ten plik jest pusty.',
  NO_FILE: 'Plik nie dotarł do serwera. Wybierz go jeszcze raz.',
  FILE_TOO_LARGE: 'Plik jest za duży (maksymalnie 5 MB).',
  UNKNOWN_FORMAT: 'Nie rozpoznaję tego pliku. Na razie działa eksport CSV z Millennium.',
  UNREADABLE_ROWS: 'Niektórych wierszy nie da się odczytać.',
  TOO_MANY_ROWS: 'Za dużo wierszy w jednym pliku. Wyeksportuj krótszy okres.',
  ALREADY_IMPORTED: 'Ten plik był już zaimportowany.',
  PREVIEW_EXPIRED: 'Podgląd wygasł. Wybierz plik jeszcze raz.',
};

/** Polish text for an API error. */
export function errorMessage(error: unknown): string {
  if (error instanceof HttpErrorResponse) {
    const code = (error.error as { error?: string } | null)?.error;
    if (code && MESSAGES[code]) return MESSAGES[code];
    if (error.status === 0)
      return 'Brak połączenia z serwerem. Sprawdź, czy Tailscale jest włączony.';
    if (error.status === 403) return 'Sesja wygasła. Odśwież stronę i spróbuj ponownie.';
  }
  return 'Coś poszło nie tak. Spróbuj ponownie.';
}
