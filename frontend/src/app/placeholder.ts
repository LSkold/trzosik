import { ChangeDetectionStrategy, Component, OnInit, inject, input } from '@angular/core';
import { RouterLink } from '@angular/router';
import { StatusService } from './status';

/** Empty tab for the skeleton. Each tab gets its real screen in a later milestone. */
@Component({
  selector: 'app-placeholder',
  imports: [RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <h1>{{ title() }}</h1>
    <section class="card">
      <p class="lead">Wkrótce</p>
      <p class="caption">Ten ekran pojawi się w etapie {{ milestone() }}.</p>
      @if (importLink()) {
        <a class="cta" routerLink="/import">Zaimportuj wyciąg</a>
        <a class="cta secondary" routerLink="/przypisz">Przypisz kategorie</a>
      }
    </section>

    <section class="card status" aria-live="polite">
      @switch (status.state().kind) {
        @case ('loading') {
          <p class="caption">Sprawdzam połączenie z serwerem…</p>
        }
        @case ('ok') {
          <p><span class="dot ok" aria-hidden="true"></span> Serwer działa</p>
          <p class="caption">Wersja {{ version() }}</p>
        }
        @case ('error') {
          <p><span class="dot err" aria-hidden="true"></span> Brak połączenia z serwerem</p>
          <button type="button" (click)="status.refresh()">Spróbuj ponownie</button>
        }
      }
    </section>
  `,
  styles: `
    :host {
      display: block;
      padding: 8px 16px 24px;
    }
    h1 {
      font-size: 16px;
      font-weight: 800;
      margin: 8px 0 12px;
    }
    .card {
      background: var(--surface);
      border-radius: 22px;
      padding: 16px 18px;
      margin-bottom: 12px;
    }
    .card p {
      margin: 0;
    }
    .lead {
      font-size: 20px;
      font-weight: 800;
    }
    .caption {
      color: var(--muted);
      font-size: 13px;
      margin-top: 4px !important;
    }
    .status p:first-child {
      font-weight: 700;
      display: flex;
      align-items: center;
      gap: 8px;
    }
    .dot {
      width: 10px;
      height: 10px;
      border-radius: 999px;
      display: inline-block;
    }
    .dot.ok {
      background: var(--positive);
    }
    .dot.err {
      background: var(--attention);
    }
    .cta {
      display: inline-flex;
      align-items: center;
      margin-top: 12px;
      min-height: 44px;
      padding: 0 20px;
      border-radius: 999px;
      background: var(--accent);
      color: var(--ink);
      font-weight: 800;
      text-decoration: none;
    }
    .cta.secondary {
      margin-left: 8px;
      background: var(--bg);
      border: 1px solid var(--tint);
    }
    button {
      margin-top: 12px;
      min-height: 44px;
      padding: 0 20px;
      border: 0;
      border-radius: 999px;
      background: var(--accent);
      color: var(--ink);
      font: inherit;
      font-weight: 800;
    }
  `,
})
export class Placeholder implements OnInit {
  readonly title = input('');
  readonly milestone = input(0);
  readonly importLink = input(false);
  protected readonly status = inject(StatusService);

  protected version(): string {
    const s = this.status.state();
    return s.kind === 'ok' ? s.status.version : '';
  }

  ngOnInit(): void {
    if (this.status.state().kind !== 'ok') this.status.refresh();
  }
}
