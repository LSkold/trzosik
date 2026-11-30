import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { Router } from '@angular/router';
import { AuthService, errorMessage } from './auth';

@Component({
  selector: 'app-code',
  imports: [FormsModule],
  styleUrl: './auth-page.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <h1>Kod z aplikacji</h1>
    @if (recovery()) {
      <p class="lead">
        Wpisz jeden z kodów zapasowych, które zapisaliście przy włączaniu weryfikacji dwuetapowej.
      </p>
    } @else {
      <p class="lead">Wpisz 6 cyfr z aplikacji Hasła (lub innej aplikacji z kodami).</p>
    }
    <form class="card" (ngSubmit)="submit()">
      <label>
        {{ recovery() ? 'Kod zapasowy' : 'Kod' }}
        @if (recovery()) {
          <input
            name="code"
            class="code"
            autocomplete="off"
            autocapitalize="characters"
            required
            [(ngModel)]="code"
          />
        } @else {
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
        }
      </label>
      @if (error()) {
        <p class="error" role="alert">{{ error() }}</p>
      }
      <button class="primary" type="submit" [disabled]="busy()">Zaloguj</button>
      <button class="link" type="button" (click)="toggle()">
        {{
          recovery() ? 'Mam dostęp do aplikacji z kodami' : 'Nie mam telefonu? Użyj kodu zapasowego'
        }}
      </button>
    </form>
  `,
})
export class Code {
  private readonly auth = inject(AuthService);
  private readonly router = inject(Router);
  protected code = '';
  protected readonly recovery = signal(false);
  protected readonly busy = signal(false);
  protected readonly error = signal('');

  toggle(): void {
    this.recovery.update((r) => !r);
    this.code = '';
    this.error.set('');
  }

  async submit(): Promise<void> {
    this.busy.set(true);
    this.error.set('');
    try {
      await this.auth.verifyCode(this.code.trim());
      await this.router.navigateByUrl('/wydatki');
    } catch (e) {
      this.error.set(errorMessage(e));
      this.code = '';
    } finally {
      this.busy.set(false);
    }
  }
}
