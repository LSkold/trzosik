import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  OnInit,
  computed,
  inject,
  signal,
} from '@angular/core';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { errorMessage } from '../auth/auth';
import { Category, CategoryService } from '../category/category.service';
import { formatDate, formatMoney } from '../shared/money';
import {
  MonthTransaction,
  SpendingService,
  monthName,
  parseId,
  parseMonth,
} from './spending.service';

/**
 * The transactions behind a category bar, or the month's transfers between
 * our own accounts. Each row can be marked (or unmarked) as such a transfer:
 * it then counts as neither income nor spending. Tapping a payment opens its
 * categories: a new choice applies to the whole merchant, as on "Przypisz".
 */
@Component({
  selector: 'app-transactions-page',
  imports: [RouterLink],
  styleUrls: ['../auth/auth-page.css', './spending-page.css', './transactions-page.css'],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <a class="back" routerLink="/wydatki" [queryParams]="{ month: month(), owner: owner() }"
      >‹ Wydatki</a
    >
    <h1>{{ title() }}</h1>
    <!-- Its own month switcher: a month whose rows are all transfers isn't in the summary's list. -->
    <div class="month small" role="group" aria-label="Miesiąc">
      <button type="button" class="arrow" (click)="step(-1)" aria-label="Poprzedni miesiąc">
        <svg viewBox="0 0 24 24" aria-hidden="true"><path d="M15 5l-7 7 7 7" /></svg>
      </button>
      <span class="pill" aria-live="polite">{{ monthLabel() }}</span>
      <button type="button" class="arrow" (click)="step(1)" aria-label="Następny miesiąc">
        <svg viewBox="0 0 24 24" aria-hidden="true"><path d="M9 5l7 7-7 7" /></svg>
      </button>
    </div>
    @if (internal()) {
      <p class="hint">
        Przelewy między naszymi kontami nie liczą się ani do wpływów, ani do wydatków.
      </p>
    }

    @if (loading()) {
      <p class="hint" aria-live="polite">Wczytuję…</p>
    } @else if (loadFailed()) {
      <p class="error" role="alert">{{ error() }}</p>
      <button class="primary" type="button" (click)="load()">Spróbuj ponownie</button>
    } @else {
      @if (error()) {
        <p class="error" role="alert">{{ error() }}</p>
      }
      @if (note()) {
        <p class="note" aria-live="polite">{{ note() }}</p>
      }
      @if (rows().length === 0) {
        <p class="hint">Nic tu nie ma w tym miesiącu.</p>
      } @else {
        <ul class="list">
          @for (t of rows(); track t.id) {
            <li class="card tx">
              @if (changeable(t)) {
                <button
                  type="button"
                  class="head"
                  [attr.aria-expanded]="open() === t.id"
                  [attr.aria-controls]="'cat-' + t.id"
                  (click)="openPicker(t)"
                >
                  <span class="row">
                    <span class="name">{{ t.merchant }}</span>
                    <span class="amount">{{ money(t) }}</span>
                  </span>
                  <span class="hint"
                    >{{ date(t.date) }} · {{ t.account }} ({{ t.owner }})
                    @if (categoryOf(t); as name) {
                      · <span class="current">{{ name }}</span>
                    }
                  </span>
                </button>
                @if (open() === t.id) {
                  <div class="picker" [id]="'cat-' + t.id">
                    @if (choices().length === 0) {
                      <p class="hint">Nie udało się wczytać kategorii.</p>
                    } @else {
                      <div class="chips" role="group" aria-label="Zmień kategorię">
                        @for (c of choices(); track c.id) {
                          <button
                            type="button"
                            class="chip"
                            [class.on]="c.id === t.categoryId"
                            [attr.aria-pressed]="c.id === t.categoryId"
                            [disabled]="saving()"
                            (click)="choose(t, c)"
                          >
                            {{ c.name }}
                          </button>
                        }
                      </div>
                      <p class="hint">
                        Zmiana dotyczy wszystkich transakcji tego sprzedawcy, także przyszłych.
                      </p>
                    }
                  </div>
                }
              } @else {
                <p class="row">
                  <span class="name">{{ t.merchant ?? 'Bez nazwy' }}</span>
                  <span class="amount">{{ money(t) }}</span>
                </p>
                <p class="hint">{{ date(t.date) }} · {{ t.account }} ({{ t.owner }})</p>
              }
              <button type="button" class="mark" [disabled]="busy().has(t.id)" (click)="toggle(t)">
                {{
                  t.internal
                    ? 'To nie przelew między naszymi kontami'
                    : 'To przelew między naszymi kontami'
                }}
              </button>
            </li>
          }
        </ul>
        @if (total() > rows().length + removed()) {
          <p class="hint">Pokazuję {{ rows().length }} najnowszych z {{ total() - removed() }}.</p>
        }
      }
    }
  `,
})
export class TransactionsPage implements OnInit {
  private readonly service = inject(SpendingService);
  private readonly categoriesService = inject(CategoryService);
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly destroyRef = inject(DestroyRef);

  protected readonly month = signal('');
  protected readonly category = signal<number | null>(null);
  protected readonly owner = signal<number | null>(null);
  protected readonly internal = signal(false);
  private readonly categories = signal<Category[]>([]);
  protected readonly categoryName = computed(
    () => this.categories().find((c) => c.id === this.category())?.name ?? '',
  );
  /** Spending categories only: a merchant's choice is about its payments. */
  protected readonly choices = computed(() =>
    this.categories().filter((c) => c.kind === 'SPENDING'),
  );
  /** The row whose categories are shown, one at a time. */
  protected readonly open = signal<number | null>(null);
  protected readonly saving = signal(false);

  protected readonly rows = signal<MonthTransaction[]>([]);
  protected readonly total = signal(0);
  /** Rows moved out of this list by a tap (marked or unmarked). */
  protected readonly removed = signal(0);
  protected readonly loading = signal(true);
  protected readonly loadFailed = signal(false);
  /** Rows whose mark is being saved; each is its own request. */
  protected readonly busy = signal<ReadonlySet<number>>(new Set());
  protected readonly error = signal('');
  protected readonly note = signal('');

  protected readonly title = computed(() =>
    this.internal() ? 'Przelewy między naszymi kontami' : this.categoryName() || 'Transakcje',
  );
  protected readonly monthLabel = computed(() =>
    this.month() ? monthName(this.month(), new Date().getFullYear()) : '',
  );

  ngOnInit(): void {
    const sub = this.route.queryParamMap.subscribe((q) => {
      this.month.set(parseMonth(q.get('month')) ?? currentMonth());
      this.category.set(parseId(q.get('category')));
      this.owner.set(parseId(q.get('owner')));
      this.internal.set(q.get('internal') === 'true');
      void this.load();
    });
    this.destroyRef.onDestroy(() => sub.unsubscribe());
  }

  protected async load(): Promise<void> {
    this.loading.set(true);
    this.loadFailed.set(false);
    this.error.set('');
    this.note.set('');
    this.removed.set(0);
    this.open.set(null);
    try {
      const [page, categories] = await Promise.all([
        this.page(),
        // For the title and the picker: if it fails, the rows still show under "Transakcje".
        this.internal() ? Promise.resolve([]) : this.categoriesService.categories().catch(() => []),
      ]);
      this.rows.set(page.rows);
      this.total.set(page.total);
      this.categories.set(categories);
    } catch (e) {
      this.error.set(errorMessage(e));
      this.loadFailed.set(true);
    } finally {
      this.loading.set(false);
    }
  }

  private page() {
    return this.service.transactions({
      month: this.month(),
      category: this.internal() ? null : this.category(),
      owner: this.owner(),
      internal: this.internal(),
    });
  }

  /** A payment with a merchant can change category; a row with no merchant has nothing to remember it by. */
  protected changeable(t: MonthTransaction): boolean {
    return t.merchantId != null && !t.internal && t.amountMinor < 0;
  }

  protected categoryOf(t: MonthTransaction): string {
    return this.categories().find((c) => c.id === t.categoryId)?.name ?? '';
  }

  protected openPicker(t: MonthTransaction): void {
    this.open.update((id) => (id === t.id ? null : t.id));
  }

  /**
   * Saves the merchant's category (learned for its future payments too), then
   * fetches the list again: every row of that merchant may have moved.
   */
  protected async choose(t: MonthTransaction, c: Category): Promise<void> {
    if (this.saving() || t.merchantId == null) return;
    if (c.id === t.categoryId) {
      this.open.set(null);
      return;
    }
    this.saving.set(true);
    this.error.set('');
    try {
      await this.categoriesService.choose(t.merchantId, c.id);
      this.open.set(null);
      this.note.set(`Gotowe. ${t.merchant}: ${c.name}, także w przyszłych transakcjach.`);
      try {
        const page = await this.page();
        this.rows.set(page.rows);
        this.total.set(page.total);
        this.removed.set(0);
      } catch {
        // Saved anyway: the merchant's rows that had this category (payments and refunds) now have the new one.
        const moved = (r: MonthTransaction) =>
          r.merchantId === t.merchantId && !r.internal && r.categoryId === t.categoryId;
        const leaving = this.category() != null ? this.rows().filter(moved).length : 0;
        this.rows.update((rows) =>
          this.category() != null
            ? rows.filter((r) => !moved(r))
            : rows.map((r) => (moved(r) ? { ...r, categoryId: c.id } : r)),
        );
        this.removed.update((n) => n + leaving);
      }
    } catch (e) {
      this.error.set(errorMessage(e));
    } finally {
      this.saving.set(false);
    }
  }

  /** One calendar month back or forward, keeping category, person and list. */
  protected step(delta: number): void {
    const [y, m] = this.month().split('-').map(Number);
    const d = new Date(Date.UTC(y, m - 1 + delta, 1));
    const month = `${d.getUTCFullYear()}-${String(d.getUTCMonth() + 1).padStart(2, '0')}`;
    void this.router.navigate([], {
      queryParams: { month },
      queryParamsHandling: 'merge',
      replaceUrl: true,
    });
  }

  /** Marks or unmarks the row; it then belongs to the other list, so it leaves this one. */
  protected async toggle(t: MonthTransaction): Promise<void> {
    if (this.busy().has(t.id)) return;
    this.busy.update((ids) => new Set(ids).add(t.id));
    this.error.set('');
    try {
      await this.service.setInternal(t.id, !t.internal);
      this.rows.update((rows) => rows.filter((r) => r.id !== t.id));
      this.removed.update((n) => n + 1);
      this.note.set(
        t.internal
          ? 'Gotowe. Ta transakcja liczy się znowu do wpływów lub wydatków.'
          : 'Gotowe. Ta transakcja nie liczy się już do wpływów ani wydatków.',
      );
    } catch (e) {
      this.error.set(errorMessage(e));
    } finally {
      this.busy.update((ids) => {
        const next = new Set(ids);
        next.delete(t.id);
        return next;
      });
    }
  }

  protected money(t: MonthTransaction): string {
    return formatMoney(t.amountMinor, t.currency, { sign: true });
  }

  protected date(iso: string): string {
    return formatDate(iso);
  }
}

/** This month in Warsaw, the same "this month" as the backend's summary. */
function currentMonth(): string {
  const parts = new Intl.DateTimeFormat('en-CA', {
    timeZone: 'Europe/Warsaw',
    year: 'numeric',
    month: '2-digit',
  }).formatToParts(new Date());
  const get = (t: string) => parts.find((p) => p.type === t)!.value;
  return `${get('year')}-${get('month')}`;
}
