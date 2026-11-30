import { ChangeDetectionStrategy, Component, inject } from '@angular/core';
import { RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';
import { AuthService } from './auth/auth';

@Component({
  selector: 'app-root',
  imports: [RouterOutlet, RouterLink, RouterLinkActive],
  templateUrl: './app.html',
  styleUrl: './app.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class App {
  /** Tabs and the account button only once fully logged in. */
  protected readonly loggedIn = inject(AuthService).loggedIn;
  protected readonly tabs = [
    { path: '/wydatki', label: 'Wydatki' },
    { path: '/subskrypcje', label: 'Subskrypcje' },
    { path: '/oszczednosci', label: 'Oszczędności' },
  ];
}
