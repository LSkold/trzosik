import { ChangeDetectionStrategy, Component, OnInit, inject, signal } from '@angular/core';
import { Router, RouterLink } from '@angular/router';
import { AuthService, Me, errorMessage } from './auth';

@Component({
  selector: 'app-account',
  imports: [RouterLink],
  styleUrl: './auth-page.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <h1>Konto</h1>
    @if (me(); as m) {
      <section class="card">
        <p style="margin:0;font-weight:800">{{ m.displayName }}</p>
        <p class="hint" style="margin:4px 0 0">{{ m.email }} · {{ m.householdName }}</p>
      </section>
    }

    <section class="card">
      <p style="margin:0 0 4px;font-weight:800">Wyciągi</p>
      <p class="hint" style="margin:0 0 12px">
        Eksport CSV z Millennium. Plik nie jest przechowywany.
      </p>
      <a class="secondary" routerLink="/import">Zaimportuj wyciąg</a>
    </section>

    <section class="card">
      <p style="margin:0 0 4px;font-weight:800">Zaproś drugą osobę</p>
      <p class="hint" style="margin:0 0 12px">Link działa raz, przez 48 godzin.</p>
      @if (inviteUrl(); as url) {
        <p class="secret">{{ url }}</p>
        <button class="primary" type="button" (click)="share(url)">Wyślij link</button>
      } @else {
        <button class="secondary" type="button" (click)="invite()" [disabled]="busy()">
          Utwórz link
        </button>
      }
    </section>

    @if (error()) {
      <p class="error" role="alert">{{ error() }}</p>
    }
    <button class="secondary" type="button" (click)="logout()">Wyloguj</button>
  `,
})
export class Account implements OnInit {
  private readonly auth = inject(AuthService);
  private readonly router = inject(Router);
  protected readonly me = signal<Me | null>(null);
  protected readonly inviteUrl = signal('');
  protected readonly busy = signal(false);
  protected readonly error = signal('');

  async ngOnInit(): Promise<void> {
    try {
      this.me.set(await this.auth.me());
    } catch (e) {
      this.error.set(errorMessage(e));
    }
  }

  async invite(): Promise<void> {
    this.busy.set(true);
    try {
      const token = await this.auth.createInvite();
      this.inviteUrl.set(`${location.origin}/zaproszenie/${token}`);
    } catch (e) {
      this.error.set(errorMessage(e));
    } finally {
      this.busy.set(false);
    }
  }

  async share(url: string): Promise<void> {
    if (navigator.share) {
      try {
        await navigator.share({ title: 'Trzosik – pilnuje Waszej kasy', url });
        return;
      } catch {
        /* cancelled: fall through to copy */
      }
    }
    await navigator.clipboard?.writeText(url).catch(() => undefined);
  }

  async logout(): Promise<void> {
    await this.auth.logout().catch(() => undefined);
    await this.router.navigateByUrl('/logowanie');
  }
}
