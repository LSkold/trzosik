import { ChangeDetectionStrategy, Component, OnInit, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { errorMessage } from '../auth/auth';
import { formatDate, formatMoney } from '../shared/money';
import { ImportBatch, ImportPreview, ImportResult, ImportService } from './import.service';

/** Choose a file → see a preview → confirm (CLAUDE.md §5). */
const FILE_UNREADABLE = 'Nie udało się odczytać pliku z telefonu. Wybierz go jeszcze raz.';

@Component({
  selector: 'app-import-page',
  imports: [RouterLink],
  styleUrls: ['../auth/auth-page.css', './import-page.css'],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <h1>Import wyciągu</h1>

    @if (result(); as r) {
      <section class="card" aria-live="polite">
        <p class="big">Gotowe</p>
        <p>
          Dodano <strong>{{ r.added }}</strong> {{ plural(r.added) }}.
          @if (r.duplicates > 0) {
            Pominięto {{ r.duplicates }} już zapisanych.
          }
        </p>
        <p class="hint">Plik nie został nigdzie zapisany.</p>
      </section>
      <div class="actions">
        <a class="primary link" routerLink="/przypisz">Przypisz kategorie</a>
        <button class="secondary" type="button" (click)="reset()">Zaimportuj kolejny plik</button>
      </div>
    } @else if (preview(); as p) {
      <section class="card">
        <p class="big">{{ p.bank }} · {{ p.rowCount }} {{ plural(p.rowCount) }}</p>
        <p class="hint">{{ date(p.periodFrom) }} – {{ date(p.periodTo) }}</p>
        @if (p.balanceCheck === 'MISMATCH') {
          <p class="warn" role="alert">
            Saldo w pliku nie zgadza się z kwotami. Sprawdź podgląd, zanim zaimportujesz.
          </p>
        }
        @if (p.repairedRows > 0) {
          <p class="hint">Poprawiono przesunięte kolumny w {{ p.repairedRows }} wierszach.</p>
        }
      </section>

      @for (a of p.accounts; track a.ref) {
        <section class="card">
          @if (a.known) {
            <p class="row">
              <strong>{{ a.label }}</strong><span class="hint">…{{ a.last4 }}</span>
            </p>
          } @else {
            <label>
              Nowe konto, kończy się na {{ a.last4 }}
              <input
                type="text"
                maxlength="40"
                [value]="labels()[a.ref] ?? a.label"
                (input)="setLabel(a.ref, $any($event.target).value)"
              />
            </label>
          }
          <p class="row amounts">
            <span
              >Wpływy <strong class="amount">{{ money(a.incomeMinor, a.currency) }}</strong></span
            >
            <span
              >Wydatki
              <strong class="amount">{{ money(a.spendingMinor, a.currency) }}</strong></span
            >
          </p>
          <p class="hint">
            {{ a.rows }} {{ plural(a.rows) }}
            @if (a.duplicates > 0) {
              · {{ a.duplicates }} już zapisanych, zostaną pominięte
            }
          </p>
        </section>
      }

      <section class="card">
        <p class="section">Pierwsze wiersze</p>
        <ul class="rows">
          @for (r of p.sample; track $index) {
            <li>
              <span class="who">
                <strong>{{ r.counterparty || r.description || '—' }}</strong>
                <span class="hint">{{ date(r.date) }}</span>
              </span>
              <span class="amount">{{ money(r.amountMinor, r.currency, true) }}</span>
            </li>
          }
        </ul>
      </section>

      @if (error()) {
        <p class="error" role="alert">{{ error() }}</p>
      }
      <div class="actions">
        <button class="primary" type="button" (click)="confirm(p)" [disabled]="busy()">
          Importuj
        </button>
        <button class="secondary" type="button" (click)="reset()" [disabled]="busy()">
          Anuluj
        </button>
      </div>
    } @else {
      <p class="lead">
        Wybierz eksport CSV z Millennium. Najpierw zobaczysz podgląd; nic nie zapisuję bez Twojej
        zgody, a sam plik nie jest nigdzie przechowywany.
      </p>
      <label class="picker primary" [class.busy]="busy()">
        {{ busy() ? 'Czytam plik…' : 'Wybierz plik' }}
        <input type="file" accept=".csv,text/csv" (change)="choose($event)" [disabled]="busy()" />
      </label>
      @if (error()) {
        <p class="error" role="alert">
          {{ error() }}
          @if (errorLines().length) {
            <br /><span class="hint">Wiersze: {{ errorLines().join(', ') }}</span>
          }
        </p>
      }

      @if (batches().length) {
        <section class="card">
          <p class="section">Ostatnie importy</p>
          <ul class="rows">
            @for (b of batches(); track b.id) {
              <li>
                <span class="who">
                  <strong>{{ b.bank }}</strong>
                  <span class="hint">{{ date(b.periodFrom) }} – {{ date(b.periodTo) }}</span>
                </span>
                <span class="hint">+{{ b.addedCount }} z {{ b.rowCount }}</span>
              </li>
            }
          </ul>
        </section>
      }
      <a class="link" routerLink="/konto">Wróć</a>
    }
  `,
})
export class ImportPage implements OnInit {
  private readonly imports = inject(ImportService);
  protected readonly preview = signal<ImportPreview | null>(null);
  protected readonly result = signal<ImportResult | null>(null);
  protected readonly batches = signal<ImportBatch[]>([]);
  protected readonly labels = signal<Record<string, string>>({});
  protected readonly busy = signal(false);
  protected readonly error = signal('');
  protected readonly errorLines = signal<number[]>([]);

  ngOnInit(): void {
    void this.loadBatches();
  }

  protected async choose(event: Event): Promise<void> {
    const input = event.target as HTMLInputElement;
    const file = input.files?.[0];
    if (!file) return;
    this.busy.set(true);
    this.error.set('');
    this.errorLines.set([]);
    try {
      // Read the file before clearing the input: on iOS, Safari drops a picked
      // file once the input is reset, and then sends the form without it.
      let content: Blob;
      try {
        content = new Blob([await file.arrayBuffer()], { type: file.type });
      } catch {
        this.error.set(FILE_UNREADABLE);
        return;
      }
      input.value = '';
      this.preview.set(await this.imports.preview(content, file.name));
      this.labels.set({});
    } catch (e) {
      this.error.set(errorMessage(e));
      const lines = (e as { error?: { lines?: number[] } }).error?.lines;
      this.errorLines.set(Array.isArray(lines) ? lines : []);
    } finally {
      input.value = '';
      this.busy.set(false);
    }
  }

  protected setLabel(ref: string, value: string): void {
    this.labels.update((l) => ({ ...l, [ref]: value }));
  }

  protected async confirm(p: ImportPreview): Promise<void> {
    this.busy.set(true);
    this.error.set('');
    try {
      this.result.set(await this.imports.confirm(p.token, this.labels()));
      this.preview.set(null);
      void this.loadBatches();
    } catch (e) {
      this.error.set(errorMessage(e));
      // The preview is used up on the server once confirm runs, so go back to the file picker.
      this.preview.set(null);
    } finally {
      this.busy.set(false);
    }
  }

  protected reset(): void {
    this.preview.set(null);
    this.result.set(null);
    this.error.set('');
    this.errorLines.set([]);
  }

  protected money(minor: number, currency: string, sign = false): string {
    return formatMoney(minor, currency, { sign });
  }

  protected date(iso: string): string {
    return formatDate(iso);
  }

  /** 1 transakcja, 2–4 transakcje, 5+ transakcji (12–14 transakcji). */
  protected plural(n: number): string {
    if (n === 1) return 'transakcja';
    const tens = n % 100;
    const ones = n % 10;
    return ones >= 2 && ones <= 4 && (tens < 12 || tens > 14) ? 'transakcje' : 'transakcji';
  }

  private async loadBatches(): Promise<void> {
    try {
      this.batches.set(await this.imports.batches());
    } catch {
      /* the list is optional */
    }
  }
}
