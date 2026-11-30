import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { Router } from '@angular/router';
import { AuthService, errorMessage } from './auth';

/** First run only: the server allows it while no account exists. */
@Component({
  selector: 'app-setup',
  imports: [FormsModule],
  styleUrl: './auth-page.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <h1>Witaj w Trzosiku</h1>
    <p class="lead">
      Załóż konto i Wasze gospodarstwo domowe. Drugą osobę zaprosisz potem linkiem.
    </p>
    <form class="card" (ngSubmit)="submit()">
      <label>
        Nazwa gospodarstwa
        <input
          name="householdName"
          maxlength="60"
          required
          placeholder="np. Dom"
          [(ngModel)]="householdName"
        />
      </label>
      <label>
        Twoje imię
        <input
          name="displayName"
          autocomplete="given-name"
          maxlength="40"
          required
          [(ngModel)]="displayName"
        />
      </label>
      <label>
        E-mail
        <input
          name="email"
          type="email"
          autocomplete="username"
          inputmode="email"
          autocapitalize="off"
          required
          [(ngModel)]="email"
        />
      </label>
      <label>
        Hasło
        <input
          name="password"
          type="password"
          autocomplete="new-password"
          minlength="12"
          required
          [(ngModel)]="password"
        />
        <span class="hint">Co najmniej 12 znaków. iPhone może zaproponować silne hasło.</span>
      </label>
      @if (error()) {
        <p class="error" role="alert">{{ error() }}</p>
      }
      <button class="primary" type="submit" [disabled]="busy()">Załóż konto</button>
    </form>
  `,
})
export class Setup {
  private readonly auth = inject(AuthService);
  private readonly router = inject(Router);
  protected householdName = '';
  protected displayName = '';
  protected email = '';
  protected password = '';
  protected readonly busy = signal(false);
  protected readonly error = signal('');

  async submit(): Promise<void> {
    this.busy.set(true);
    this.error.set('');
    try {
      await this.auth.setUp({
        householdName: this.householdName,
        displayName: this.displayName,
        email: this.email,
        password: this.password,
      });
      await this.router.navigateByUrl('/logowanie/2fa');
    } catch (e) {
      this.error.set(errorMessage(e));
    } finally {
      this.busy.set(false);
    }
  }
}
