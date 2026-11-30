import { ChangeDetectionStrategy, Component, OnInit, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { DomSanitizer, SafeUrl } from '@angular/platform-browser';
import { Router } from '@angular/router';
import { AuthService, TotpSetup as Setup, errorMessage } from './auth';

/** First login: turn on 2FA, then show the recovery codes once. */
@Component({
  selector: 'app-totp-setup',
  imports: [FormsModule],
  styleUrl: './auth-page.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (codes(); as list) {
      <h1>Kody zapasowe</h1>
      <p class="lead">
        Zapisz je w menedżerze haseł. Każdy działa raz, gdy nie masz dostępu do telefonu. Nie
        zobaczysz ich ponownie.
      </p>
      <section class="card">
        <ul class="codes">
          @for (c of list; track c) {
            <li>{{ c }}</li>
          }
        </ul>
        <button class="secondary" type="button" (click)="copyCodes(list)">
          {{ copied() ? 'Skopiowano' : 'Kopiuj wszystkie' }}
        </button>
      </section>
      <button class="primary" type="button" (click)="done()">Zapisane, dalej</button>
    } @else {
      <h1>Weryfikacja dwuetapowa</h1>
      <p class="lead">Przy każdym logowaniu poza hasłem podasz 6-cyfrowy kod. Ustawisz to raz.</p>
      @if (setup(); as s) {
        <section class="card">
          <ol class="steps">
            <li>
              Stuknij <strong>Dodaj do Haseł</strong>. iPhone otworzy aplikację Hasła; wybierz konto
              lub utwórz nowe „Trzosik”.
            </li>
            <li>Wróć tutaj i wpisz kod, który pokazuje.</li>
          </ol>
        </section>
        <a class="primary" [href]="safeUri(s)">Dodaj do Haseł</a>
        <section class="card" style="margin-top:16px">
          <p class="hint">
            Inna aplikacja albo link nie działa? Wpisz ten klucz ręcznie (typ: oparty na czasie):
          </p>
          <p class="secret">{{ s.secret }}</p>
          <button class="secondary" type="button" (click)="copySecret(s.secret)">
            {{ copied() ? 'Skopiowano' : 'Kopiuj klucz' }}
          </button>
        </section>
        <form class="card" (ngSubmit)="confirm()">
          <label>
            Kod z aplikacji
            <input
              name="code"
              class="code"
              inputmode="numeric"
              pattern="[0-9]*"
              maxlength="6"
              autocomplete="one-time-code"
              required
              [(ngModel)]="code"
            />
          </label>
          @if (error()) {
            <p class="error" role="alert">{{ error() }}</p>
          }
          <button class="primary" type="submit" [disabled]="busy()">Włącz</button>
        </form>
      } @else if (error()) {
        <p class="error" role="alert">{{ error() }}</p>
        <button class="secondary" type="button" (click)="ngOnInit()">Spróbuj ponownie</button>
      } @else {
        <p class="hint">Przygotowuję klucz…</p>
      }
    }
  `,
})
export class TotpSetup implements OnInit {
  private readonly auth = inject(AuthService);
  private readonly router = inject(Router);
  private readonly sanitizer = inject(DomSanitizer);
  protected code = '';
  protected readonly setup = signal<Setup | null>(null);
  protected readonly codes = signal<string[] | null>(null);
  protected readonly busy = signal(false);
  protected readonly error = signal('');
  protected readonly copied = signal(false);

  async ngOnInit(): Promise<void> {
    this.error.set('');
    try {
      this.setup.set(await this.auth.startTotpSetup());
    } catch (e) {
      this.error.set(errorMessage(e));
    }
  }

  /** otpauth: is not on Angular's safe-URL list; the value comes from our own server. */
  protected safeUri(s: Setup): SafeUrl {
    return s.otpauthUri.startsWith('otpauth://')
      ? this.sanitizer.bypassSecurityTrustUrl(s.otpauthUri)
      : this.sanitizer.bypassSecurityTrustUrl('about:blank');
  }

  async confirm(): Promise<void> {
    this.busy.set(true);
    this.error.set('');
    try {
      this.codes.set(await this.auth.confirmTotpSetup(this.code.trim()));
      this.copied.set(false);
    } catch (e) {
      this.error.set(errorMessage(e));
      this.code = '';
    } finally {
      this.busy.set(false);
    }
  }

  async copySecret(secret: string): Promise<void> {
    await this.copy(secret);
  }

  async copyCodes(list: string[]): Promise<void> {
    await this.copy(list.join('\n'));
  }

  async done(): Promise<void> {
    await this.router.navigateByUrl('/wydatki');
  }

  private async copy(text: string): Promise<void> {
    try {
      await navigator.clipboard.writeText(text);
      this.copied.set(true);
    } catch {
      this.copied.set(false);
    }
  }
}
