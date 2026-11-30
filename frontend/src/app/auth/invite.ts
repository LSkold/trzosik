import { ChangeDetectionStrategy, Component, OnInit, inject, input, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { Router } from '@angular/router';
import { AuthService, errorMessage } from './auth';

/** Opened from an invite link: /zaproszenie/<token>. */
@Component({
  selector: 'app-invite',
  imports: [FormsModule],
  styleUrl: './auth-page.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (householdName(); as name) {
      <h1>Dołącz do „{{ name }}”</h1>
      <p class="lead">Załóż swoje konto. Będziecie widzieć wspólny budżet.</p>
      <form class="card" (ngSubmit)="submit()">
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
        <button class="primary" type="submit" [disabled]="busy()">Dołącz</button>
      </form>
    } @else if (error()) {
      <h1>Zaproszenie</h1>
      <p class="error" role="alert">{{ error() }}</p>
    } @else {
      <p class="hint">Sprawdzam zaproszenie…</p>
    }
  `,
})
export class Invite implements OnInit {
  readonly token = input('');
  private readonly auth = inject(AuthService);
  private readonly router = inject(Router);
  protected displayName = '';
  protected email = '';
  protected password = '';
  protected readonly householdName = signal('');
  protected readonly busy = signal(false);
  protected readonly error = signal('');

  async ngOnInit(): Promise<void> {
    try {
      this.householdName.set((await this.auth.inviteInfo(this.token())).householdName);
    } catch (e) {
      this.error.set(errorMessage(e));
    }
  }

  async submit(): Promise<void> {
    this.busy.set(true);
    this.error.set('');
    try {
      await this.auth.acceptInvite({
        token: this.token(),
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
