import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { Router } from '@angular/router';
import { AuthService, errorMessage, routeFor } from './auth';

@Component({
  selector: 'app-login',
  imports: [FormsModule],
  styleUrl: './auth-page.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <h1>Zaloguj się</h1>
    <p class="lead">Trzosik – pilnuje Waszej kasy.</p>
    <form class="card" (ngSubmit)="submit()">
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
          autocomplete="current-password"
          required
          [(ngModel)]="password"
        />
      </label>
      @if (error()) {
        <p class="error" role="alert">{{ error() }}</p>
      }
      <button class="primary" type="submit" [disabled]="busy()">Dalej</button>
    </form>
  `,
})
export class Login {
  private readonly auth = inject(AuthService);
  private readonly router = inject(Router);
  protected email = '';
  protected password = '';
  protected readonly busy = signal(false);
  protected readonly error = signal('');

  async submit(): Promise<void> {
    this.busy.set(true);
    this.error.set('');
    try {
      const stage = await this.auth.login(this.email, this.password);
      this.password = '';
      await this.router.navigateByUrl(routeFor({ stage, noAccountsYet: false }));
    } catch (e) {
      this.error.set(errorMessage(e));
    } finally {
      this.busy.set(false);
    }
  }
}
