import {
  ChangeDetectionStrategy,
  Component,
  OnInit,
  computed,
  inject,
  signal,
} from '@angular/core';
import { RouterLink } from '@angular/router';
import { errorMessage } from '../auth/auth';
import { formatDate, formatMoney } from '../shared/money';
import { Category, CategoryService, UncategorizedMerchant } from './category.service';

/**
 * "Przypisz": one merchant at a time, one tap picks its category. The choice
 * applies to all its transactions, past and future.
 */
@Component({
  selector: 'app-assign-page',
  imports: [RouterLink],
  styleUrls: ['../auth/auth-page.css', './assign-page.css'],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <h1>Przypisz kategorie</h1>

    @if (loading()) {
      <p class="hint" aria-live="polite">Wczytuję…</p>
    } @else if (loadFailed()) {
      <p class="error" role="alert">{{ error() }}</p>
      <button class="primary" type="button" (click)="load()">Spróbuj ponownie</button>
    } @else if (current(); as m) {
      <p class="hint progress" aria-live="polite">{{ position() }} z {{ total() }}</p>
      <section class="card merchant">
        <p class="big">{{ m.name }}</p>
        <p class="row">
          <span class="hint"
            >{{ m.count }} {{ plural(m.count) }} · ostatnio {{ date(m.lastDate) }}</span
          >
          <span class="amount">{{ money(m.totalMinor) }}</span>
        </p>
        @if (m.example) {
          <p class="example">„{{ m.example }}”</p>
        }
      </section>

      <p class="section">Wybierz kategorię</p>
      @if (suggested(m); as s) {
        <p class="hint">Podpowiedź: {{ s.name }}</p>
      }
      <div class="chips" role="group" aria-label="Kategorie">
        @for (c of choices(); track c.id) {
          <button
            type="button"
            class="chip"
            [class.suggested]="c.id === m.suggestedCategoryId"
            [attr.aria-label]="c.id === m.suggestedCategoryId ? c.name + ' (podpowiedź)' : null"
            [disabled]="busy()"
            (click)="choose(m, c)"
          >
            {{ c.name }}
          </button>
        }
      </div>

      @if (error()) {
        <p class="error" role="alert">{{ error() }}</p>
      }
      <!-- The note is about the chips, so it stays above the line that sets "Pomiń" apart. -->
      <p class="hint">
        Wybór zapamiętam dla wszystkich transakcji tego sprzedawcy, także przyszłych.
      </p>
      <div class="actions">
        <button class="secondary" type="button" (click)="skip()" [disabled]="busy()">Pomiń</button>
      </div>
    } @else {
      <section class="card" aria-live="polite">
        @if (skipped().size > 0) {
          <p class="big">Na razie koniec</p>
          <p class="hint">
            Pominięci sprzedawcy: {{ skipped().size }}. Pokażę ich znowu przy następnym wejściu.
          </p>
        } @else {
          <p class="big">Wszystko przypisane</p>
          <p class="hint">Nie ma już transakcji bez kategorii.</p>
        }
        @if (done() > 0) {
          <p class="hint">Przypisane teraz: {{ done() }}.</p>
        }
      </section>
      <a class="primary link" routerLink="/wydatki">Wróć do wydatków</a>
    }
  `,
})
export class AssignPage implements OnInit {
  private readonly service = inject(CategoryService);

  protected readonly loading = signal(true);
  protected readonly loadFailed = signal(false);
  protected readonly busy = signal(false);
  protected readonly error = signal('');
  protected readonly merchants = signal<UncategorizedMerchant[]>([]);
  protected readonly categories = signal<Category[]>([]);
  protected readonly index = signal(0);
  protected readonly done = signal(0);
  /** Merchants skipped in this visit, so a reload of the list doesn't bring them back. */
  protected readonly skipped = signal<ReadonlySet<number>>(new Set());
  /** All merchants waiting when the visit started (the list comes in pages). */
  private readonly waiting = signal(0);

  protected readonly current = computed(() => this.merchants()[this.index()] ?? null);
  protected readonly total = computed(() => this.waiting());
  protected readonly position = computed(() => this.done() + this.skipped().size + 1);
  /** Only spending categories: the list holds payments, and money in is Wpływy on its own. */
  protected readonly choices = computed(() =>
    this.categories().filter((c) => c.kind === 'SPENDING'),
  );

  ngOnInit(): Promise<void> {
    return this.load();
  }

  protected async load(): Promise<void> {
    this.loading.set(true);
    this.loadFailed.set(false);
    this.error.set('');
    try {
      const [categories, list] = await Promise.all([
        this.service.categories(),
        this.service.uncategorized([...this.skipped()]),
      ]);
      this.categories.set(categories);
      this.waiting.set(list.total + this.done() + this.skipped().size);
      this.show(list.merchants);
    } catch (e) {
      this.error.set(errorMessage(e));
      this.loadFailed.set(true);
    } finally {
      this.loading.set(false);
    }
  }

  private show(merchants: UncategorizedMerchant[]): void {
    this.merchants.set(merchants.filter((m) => !this.skipped().has(m.id)));
    this.index.set(0);
  }

  /** After the last merchant of a page, fetch the next one if more are waiting. */
  private async next(): Promise<void> {
    this.index.update((i) => i + 1);
    if (this.current() || this.position() > this.total()) return;
    try {
      this.show((await this.service.uncategorized([...this.skipped()])).merchants);
    } catch (e) {
      // Not "everything assigned": say what failed and offer a retry.
      this.error.set(errorMessage(e));
      this.loadFailed.set(true);
    }
  }

  protected async choose(m: UncategorizedMerchant, c: Category): Promise<void> {
    this.busy.set(true);
    this.error.set('');
    try {
      await this.service.choose(m.id, c.id);
      this.done.update((n) => n + 1);
      await this.next();
    } catch (e) {
      this.error.set(errorMessage(e));
    } finally {
      this.busy.set(false);
    }
  }

  protected async skip(): Promise<void> {
    const m = this.current();
    if (!m) return;
    this.error.set('');
    this.skipped.update((s) => new Set(s).add(m.id));
    this.busy.set(true);
    try {
      await this.next();
    } finally {
      this.busy.set(false);
    }
  }

  /** The suggested category, if it is one of the choices. */
  protected suggested(m: UncategorizedMerchant): Category | null {
    return this.choices().find((c) => c.id === m.suggestedCategoryId) ?? null;
  }

  protected money(minor: number): string {
    return formatMoney(minor, 'PLN', { sign: true });
  }

  protected date(iso: string): string {
    return formatDate(iso);
  }

  /** 1 transakcja, 2–4 transakcje, 5+ transakcji (12–14 transakcji). */
  protected plural(n: number): string {
    if (n === 1) return 'transakcja';
    return few(n) ? 'transakcje' : 'transakcji';
  }
}

function few(n: number): boolean {
  const tens = n % 100;
  const ones = n % 10;
  return ones >= 2 && ones <= 4 && (tens < 12 || tens > 14);
}
