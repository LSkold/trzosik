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
}

/** Categories and the household's choice per merchant (CLAUDE.md §5, "Categorization"). */
@Injectable({ providedIn: 'root' })
export class CategoryService {
  private readonly http = inject(HttpClient);

  categories(): Promise<Category[]> {
    return firstValueFrom(this.http.get<Category[]>('/api/categories'));
  }

  uncategorized(): Promise<UncategorizedMerchant[]> {
    return firstValueFrom(this.http.get<UncategorizedMerchant[]>('/api/merchants/uncategorized'));
  }

  choose(merchantId: number, categoryId: number): Promise<{ updated: number }> {
    return firstValueFrom(
      this.http.put<{ updated: number }>(`/api/merchants/${merchantId}/category`, { categoryId }),
    );
  }
}
