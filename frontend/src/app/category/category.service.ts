import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';

export interface Category {
  id: number;
  code: string;
  name: string;
  kind: 'SPENDING' | 'INCOME' | 'NONE';
}

/** A merchant whose transactions have no category yet. */
export interface UncategorizedMerchant {
  id: number;
  name: string;
  count: number;
  totalMinor: number;
  lastDate: string;
  example: string | null;
  /** The category the app suggests (plain rules, no AI); highlighted, never applied by itself. */
  suggestedCategoryId: number | null;
}

/** One page of merchants without a category; `total` counts all of them. */
export interface UncategorizedList {
  total: number;
  merchants: UncategorizedMerchant[];
}

/** Categories and the household's choice per merchant (CLAUDE.md §5, "Categorization"). */
@Injectable({ providedIn: 'root' })
export class CategoryService {
  private readonly http = inject(HttpClient);

  categories(): Promise<Category[]> {
    return firstValueFrom(this.http.get<Category[]>('/api/categories'));
  }

  /** `exclude`: merchants skipped in this visit, so the next page brings new ones. */
  uncategorized(exclude: readonly number[] = []): Promise<UncategorizedList> {
    const query = exclude.length ? `?exclude=${exclude.join(',')}` : '';
    return firstValueFrom(this.http.get<UncategorizedList>(`/api/merchants/uncategorized${query}`));
  }

  choose(merchantId: number, categoryId: number): Promise<{ updated: number }> {
    return firstValueFrom(
      this.http.put<{ updated: number }>(`/api/merchants/${merchantId}/category`, { categoryId }),
    );
  }
}
