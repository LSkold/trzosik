import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';

/** Net spending of a category in the month; negative when its refunds beat its payments. */
export interface CategoryTotal {
  id: number;
  code: string;
  name: string;
  amountMinor: number;
}

/** "Spożywcze +150% względem października". */
export interface Fact {
  categoryId: number;
  name: string;
  currentMinor: number;
  previousMinor: number;
  percent: number;
  previousMonth: string;
}

export interface Member {
  userId: number;
  name: string;
}

export interface Summary {
  month: string;
  ownerUserId: number | null;
  incomeMinor: number;
  spendingMinor: number;
  leftMinor: number;
  usedPercent: number | null;
  categories: CategoryTotal[];
  fact: Fact | null;
  months: string[];
  members: Member[];
}

export interface MonthTransaction {
  id: number;
  date: string;
  amountMinor: number;
  currency: string;
  merchantId: number | null;
  merchant: string | null;
  account: string;
  owner: string;
  categoryId: number | null;
  internal: boolean;
  internalSource: 'ACCOUNT' | 'USER' | null;
}

export interface TransactionPage {
  total: number;
  rows: MonthTransaction[];
}

/** The Wydatki screen's data (CLAUDE.md §4.1). */
@Injectable({ providedIn: 'root' })
export class SpendingService {
  private readonly http = inject(HttpClient);

  /** `month` null: this month, or the latest with data. `owner` null: the whole household. */
  summary(month: string | null, owner: number | null): Promise<Summary> {
    let params = new HttpParams();
    if (month) params = params.set('month', month);
    if (owner != null) params = params.set('owner', owner);
    return firstValueFrom(this.http.get<Summary>('/api/spending/summary', { params }));
  }

  /** The rows behind a category bar, or (`internal`) the month's transfers between our accounts. */
  transactions(q: {
    month: string;
    category?: number | null;
    owner?: number | null;
    internal?: boolean;
  }): Promise<TransactionPage> {
    let params = new HttpParams().set('month', q.month);
    if (q.category != null) params = params.set('category', q.category);
    if (q.owner != null) params = params.set('owner', q.owner);
    if (q.internal) params = params.set('internal', true);
    return firstValueFrom(this.http.get<TransactionPage>('/api/spending/transactions', { params }));
  }

  setInternal(transactionId: number, internal: boolean): Promise<void> {
    return firstValueFrom(
      this.http.put<void>(`/api/transactions/${transactionId}/internal`, { internal }),
    );
  }
}

const MONTHS = [
  'Styczeń',
  'Luty',
  'Marzec',
  'Kwiecień',
  'Maj',
  'Czerwiec',
  'Lipiec',
  'Sierpień',
  'Wrzesień',
  'Październik',
  'Listopad',
  'Grudzień',
];
/** Genitive, for "względem października". */
const MONTHS_GEN = [
  'stycznia',
  'lutego',
  'marca',
  'kwietnia',
  'maja',
  'czerwca',
  'lipca',
  'sierpnia',
  'września',
  'października',
  'listopada',
  'grudnia',
];

/** "2026-11" → "Listopad"; another year than `currentYear` adds it: "Listopad 2025". */
export function monthName(ym: string, currentYear?: number): string {
  const [y, m] = ym.split('-').map(Number);
  const name = MONTHS[m - 1];
  return currentYear != null && y !== currentYear ? `${name} ${y}` : name;
}

/** "2026-10" → "października". */
export function monthGenitive(ym: string): string {
  return MONTHS_GEN[Number(ym.split('-')[1]) - 1];
}

/** A `month` query parameter: "2026-11", or null when missing or malformed. */
export function parseMonth(value: string | null): string | null {
  return value != null && /^\d{4}-(0[1-9]|1[0-2])$/.test(value) ? value : null;
}

/** An id query parameter (`owner`, `category`): a positive whole number, or null. */
export function parseId(value: string | null): number | null {
  if (value == null || !/^\d+$/.test(value)) return null;
  const n = Number(value);
  return Number.isSafeInteger(n) && n > 0 ? n : null;
}
