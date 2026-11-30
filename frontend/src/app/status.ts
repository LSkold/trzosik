import { HttpClient } from '@angular/common/http';
import { Injectable, inject, signal } from '@angular/core';

export interface BackendStatus {
  app: string;
  version: string;
  database: boolean;
  schemaVersion: number;
}

export type StatusState = { kind: 'loading' } | { kind: 'ok'; status: BackendStatus } | { kind: 'error' };

/** Checks that the PWA reaches the backend (and the backend its database). */
@Injectable({ providedIn: 'root' })
export class StatusService {
  private readonly http = inject(HttpClient);
  readonly state = signal<StatusState>({ kind: 'loading' });

  refresh(): void {
    this.state.set({ kind: 'loading' });
    this.http.get<BackendStatus>('/api/status').subscribe({
      next: (status) => this.state.set({ kind: 'ok', status }),
      error: () => this.state.set({ kind: 'error' }),
    });
  }
}
