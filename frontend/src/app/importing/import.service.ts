import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';

export interface AccountPreview {
  ref: string;
  last4: string;
  known: boolean;
  label: string;
  currency: string;
  rows: number;
  incomeMinor: number;
  spendingMinor: number;
  duplicates: number;
}

export interface RowPreview {
  accountRef: string;
  date: string;
  amountMinor: number;
  currency: string;
  counterparty: string;
  description: string;
}

export interface ImportPreview {
  token: string;
  bank: string;
  periodFrom: string;
  periodTo: string;
  rowCount: number;
  repairedRows: number;
  balanceCheck: 'OK' | 'MISMATCH' | 'NONE';
  accounts: AccountPreview[];
  sample: RowPreview[];
}

export interface ImportResult {
  batchId: number;
  added: number;
  duplicates: number;
}

export interface ImportBatch {
  id: number;
  bank: string;
  periodFrom: string;
  periodTo: string;
  rowCount: number;
  addedCount: number;
  createdAt: string;
}

/** Statement import (CLAUDE.md §5): choose a file → preview → confirm. */
@Injectable({ providedIn: 'root' })
export class ImportService {
  private readonly http = inject(HttpClient);

  preview(content: Blob, name: string): Promise<ImportPreview> {
    const form = new FormData();
    form.append('file', content, name);
    return firstValueFrom(this.http.post<ImportPreview>('/api/imports', form));
  }

  confirm(token: string, labels: Record<string, string>): Promise<ImportResult> {
    return firstValueFrom(
      this.http.post<ImportResult>(`/api/imports/${encodeURIComponent(token)}/confirm`, { labels }),
    );
  }

  batches(): Promise<ImportBatch[]> {
    return firstValueFrom(this.http.get<ImportBatch[]>('/api/imports'));
  }
}
