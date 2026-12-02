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
      <div class="chips" role="group" aria-label="Kategorie">
        @for (c of choices(); track c.id) {
          <button
            type="button"
            class="chip"
            [class.income]="c.kind === 'INCOME'"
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
      <div class="actions">
        <button class="secondary" type="button" (click)="skip()" [disabled]="busy()">Pomiń</button>
      </div>
      <p class="hint">
        Wybór zapamiętam dla wszystkich transakcji tego sprzedawcy, także przyszłych.
      </p>
    } @else {
      <section class="card" aria-live="polite">
        <p class="big">Wszystko przypisane</p>
        @if (done() > 0) {
          <p class="hint">Przypisane kategorie: {{ done() }}.</p>
        } @else {
          <p class="hint">Nie ma transakcji bez kategorii.</p>
        }
      </section>
      @if (error()) {
        <p class="error" role="alert">{{ error() }}</p>
      }
      <a class="primary link" routerLink="/wydatki">Wróć do wydatków</a>
    }
  `,
})
export class AssignPage implements OnInit {
  private readonly service = inject(CategoryService);

  protected readonly loading = signal(true);
  protected readonly busy = signal(false);
  protected readonly error = signal('');
  protected readonly merchants = signal<UncategorizedMerchant[]>([]);
  protected readonly categories = signal<Category[]>([]);
  protected readonly index = signal(0);
  protected readonly done = signal(0);

  protected readonly current = computed(() => this.merchants()[this.index()] ?? null);
  protected readonly total = computed(() => this.merchants().length);
  protected readonly position = computed(() => this.index() + 1);
  /** Spending categories first, then Wpływy; "Bez kategorii" can't be picked. */
  protected readonly choices = computed(() => this.categories().filter((c) => c.kind !== 'NONE'));

  async ngOnInit(): Promise<void> {
    try {
      const [categories, merchants] = await Promise.all([
        this.service.categories(),
        this.service.uncategorized(),
      ]);
      this.categories.set(categories);
      this.merchants.set(merchants);
    } catch (e) {
      this.error.set(errorMessage(e));
    } finally {
      this.loading.set(false);
    }
  }

  protected async choose(m: UncategorizedMerchant, c: Category): Promise<void> {
    this.busy.set(true);
    this.error.set('');
    try {
      await this.service.choose(m.id, c.id);
      this.done.update((n) => n + 1);
      this.index.update((i) => i + 1);
    } catch (e) {
      this.error.set(errorMessage(e));
    } finally {
      this.busy.set(false);
    }
  }

  protected skip(): void {
    this.error.set('');
    this.index.update((i) => i + 1);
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
