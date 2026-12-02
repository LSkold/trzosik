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
import { formatZl } from '../shared/money';
import {
  Summary,
  SpendingService,
  monthGenitive,
  monthName,
  parseId,
  parseMonth,
} from './spending.service';

const UNCATEGORIZED = 'UNCATEGORIZED';

/**
 * Wydatki (CLAUDE.md §4.1): what's left this month, income and spending, at
 * most one fact, and where the money went. Month and person are in the URL,
 * so coming back from a category's list keeps them.
 */
@Component({
  selector: 'app-spending-page',
  imports: [RouterLink],
  styleUrls: ['../auth/auth-page.css', './spending-page.css'],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (loading() && !summary()) {
      <p class="hint" aria-live="polite">Wczytuję…</p>
    } @else if (loadFailed()) {
      <p class="error" role="alert">{{ error() }}</p>
      <button class="primary" type="button" (click)="load()">Spróbuj ponownie</button>
    } @else if (summary(); as s) {
      <div class="bar-top">
        <div class="month" role="group" aria-label="Miesiąc">
          <button
            type="button"
            class="arrow"
            [disabled]="!older() || loading()"
            (click)="go(older())"
            aria-label="Poprzedni miesiąc"
          >
            <svg viewBox="0 0 24 24" aria-hidden="true"><path d="M15 5l-7 7 7 7" /></svg>
          </button>
          <span class="pill" aria-live="polite">{{ month(s.month) }}</span>
          <button
            type="button"
            class="arrow"
            [disabled]="!newer() || loading()"
            (click)="go(newer())"
            aria-label="Następny miesiąc"
          >
            <svg viewBox="0 0 24 24" aria-hidden="true"><path d="M9 5l7 7-7 7" /></svg>
          </button>
        </div>
      </div>

      @if (s.members.length > 1) {
        <div class="people" role="group" aria-label="Czyje wydatki">
          <button
            type="button"
            class="chip"
            [class.on]="s.ownerUserId == null"
            [attr.aria-pressed]="s.ownerUserId == null"
            (click)="person(null)"
          >
            Razem
          </button>
          @for (m of s.members; track m.userId) {
            <button
              type="button"
              class="chip"
              [class.on]="s.ownerUserId === m.userId"
              [attr.aria-pressed]="s.ownerUserId === m.userId"
              (click)="person(m.userId)"
            >
              {{ m.name }}
            </button>
          }
        </div>
      }

      @if (s.months.length === 0) {
        <section class="card">
          <p class="big">Nie ma jeszcze transakcji</p>
          <p class="hint">Zaimportuj wyciąg z banku, a pokażę, na co idą pieniądze.</p>
        </section>
        <a class="primary link" routerLink="/import">Zaimportuj wyciąg</a>
        <!-- A household whose rows are all transfers must still reach them, to unmark a wrong one. -->
        <a
          class="quiet"
          routerLink="/wydatki/lista"
          [queryParams]="{ month: s.month, internal: true, owner: s.ownerUserId }"
          >Przelewy między naszymi kontami</a
        >
      } @else {
        <section class="card hero">
          <p class="caption">Zostało</p>
          <p class="left amount" [class.positive]="positive(s.leftMinor)">
            {{ left(s.leftMinor) }}
          </p>
          <div class="split">
            <p>
              <span class="caption">Wpływy</span>
              <span class="amount">{{ zl(s.incomeMinor) }}</span>
            </p>
            <p>
              <span class="caption">Wydatki</span>
              <span class="amount">{{ zl(s.spendingMinor) }}</span>
            </p>
          </div>
          @if (s.usedPercent != null) {
            <div
              class="track"
              role="progressbar"
              aria-label="Wydana część wpływów"
              [attr.aria-valuenow]="s.usedPercent"
              aria-valuemin="0"
              aria-valuemax="100"
            >
              <div class="fill" [style.width.%]="clamp(s.usedPercent)"></div>
            </div>
            <p class="caption">Wydane {{ s.usedPercent }}% wpływów</p>
          }
        </section>

        @if (s.fact; as f) {
          <p class="fact">
            <svg viewBox="0 0 24 24" aria-hidden="true">
              <path d="M3 17l6-6 4 4 8-8M15 7h6v6" />
            </svg>
            <span>{{ f.name }} +{{ f.percent }}% względem {{ genitive(f.previousMonth) }}</span>
          </p>
        }

        <h2 class="section">Na co poszło</h2>
        @if (s.categories.length === 0) {
          <p class="hint">W tym miesiącu nie ma wydatków.</p>
        } @else {
          <ul class="bars">
            @for (c of s.categories; track c.id; let first = $first) {
              <li>
                <a
                  class="bar-row"
                  routerLink="/wydatki/lista"
                  [queryParams]="{ month: s.month, category: c.id, owner: s.ownerUserId }"
                >
                  <span class="row">
                    <span class="name">{{ c.name }}</span>
                    <span class="amount">{{ zl(c.amountMinor) }}</span>
                  </span>
                  <span class="bar-track" aria-hidden="true">
                    <span
                      class="bar"
                      [class.top]="first"
                      [class.none]="c.amountMinor <= 0"
                      [style.width.%]="share(c.amountMinor)"
                    ></span>
                  </span>
                </a>
              </li>
            }
          </ul>
        }

        <!-- Always there: "Przypisz" covers the whole household and every month. -->
        <a class="secondary link" [class.attention]="hasUncategorized()" routerLink="/przypisz"
          >Przypisz kategorie</a
        >
        <a
          class="quiet"
          routerLink="/wydatki/lista"
          [queryParams]="{ month: s.month, internal: true, owner: s.ownerUserId }"
          >Przelewy między naszymi kontami</a
        >
        <a class="quiet" routerLink="/import">Zaimportuj wyciąg</a>
      }
    }
  `,
})
export class SpendingPage implements OnInit {
  private readonly service = inject(SpendingService);
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly destroyRef = inject(DestroyRef);

  protected readonly summary = signal<Summary | null>(null);
  protected readonly loading = signal(true);
  protected readonly loadFailed = signal(false);
  protected readonly error = signal('');
  private month0: string | null = null;
  private owner0: number | null = null;
  private readonly thisYear = new Date().getFullYear();

  /** Months with data come newest first. */
  private readonly index = computed(() => {
    const s = this.summary();
    return s ? s.months.indexOf(s.month) : -1;
  });
  protected readonly older = computed(() => {
    const s = this.summary();
    if (!s || s.months.length === 0) return null;
    const i = this.index();
    // A month with no data (e.g. this month, before any import) steps back to the latest with data.
    if (i < 0) return s.months.find((m) => m < s.month) ?? null;
    return s.months[i + 1] ?? null;
  });
  protected readonly newer = computed(() => {
    const s = this.summary();
    if (!s) return null;
    const i = this.index();
    if (i < 0) return [...s.months].reverse().find((m) => m > s.month) ?? null;
    return i > 0 ? s.months[i - 1] : null;
  });
  protected readonly hasUncategorized = computed(
    () => this.summary()?.categories.some((c) => c.code === UNCATEGORIZED) ?? false,
  );
  private readonly biggest = computed(() =>
    Math.max(1, ...(this.summary()?.categories.map((c) => c.amountMinor) ?? [1])),
  );

  ngOnInit(): void {
    const sub = this.route.queryParamMap.subscribe((q) => {
      this.month0 = parseMonth(q.get('month'));
      this.owner0 = parseId(q.get('owner'));
      void this.load();
    });
    this.destroyRef.onDestroy(() => sub.unsubscribe());
  }

  /** Only the latest request may fill the page: quick taps must not show an older answer. */
  private loadSeq = 0;

  protected async load(): Promise<void> {
    const seq = ++this.loadSeq;
    this.loading.set(true);
    this.loadFailed.set(false);
    try {
      const summary = await this.service.summary(this.month0, this.owner0);
      if (seq === this.loadSeq) this.summary.set(summary);
    } catch (e) {
      if (seq === this.loadSeq) {
        this.error.set(errorMessage(e));
        this.loadFailed.set(true);
      }
    } finally {
      if (seq === this.loadSeq) this.loading.set(false);
    }
  }

  /** Month and person come from the URL, not the shown summary, which may still be loading. */
  protected go(month: string | null): void {
    if (!month) return;
    void this.router.navigate([], {
      queryParams: { month, owner: this.owner0 },
      replaceUrl: true,
    });
  }

  protected person(owner: number | null): void {
    void this.router.navigate([], {
      queryParams: { month: this.month0 ?? this.summary()?.month ?? null, owner },
      replaceUrl: true,
    });
  }

  protected month(ym: string): string {
    return monthName(ym, this.thisYear);
  }

  protected genitive(ym: string): string {
    return monthGenitive(ym);
  }

  /** Rounded to whole złoty first, so the sign and colour match the shown number ("0 zł", not "+0 zł"). */
  protected left(minor: number): string {
    return formatZl(wholeZl(minor), { decimals: false, sign: true });
  }

  protected positive(minor: number): boolean {
    return wholeZl(minor) > 0;
  }

  protected zl(minor: number): string {
    return formatZl(minor, { decimals: false });
  }

  protected clamp(percent: number): number {
    return Math.min(100, Math.max(0, percent));
  }

  /** Bar length against the biggest category; a net refund shows no bar. */
  protected share(minor: number): number {
    return Math.max(0, (minor / this.biggest()) * 100);
  }
}

/** Grosze rounded to whole złoty, half away from zero (as formatZl rounds). */
function wholeZl(minor: number): number {
  return Math.sign(minor) * Math.round(Math.abs(minor) / 100) * 100;
}
