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
  /** Each tab: a big icon (24px stroke paths) with a small label under it. */
  protected readonly tabs = [
    {
      path: '/wydatki',
      label: 'Wydatki',
      // a wallet
      icon: [
        'M19 8V6a1 1 0 0 0-1-1H6a2 2 0 0 0 0 4h14a1 1 0 0 1 1 1v9a1 1 0 0 1-1 1H6a2 2 0 0 1-2-2V7',
        'M16.5 14.5h.01',
      ],
    },
    {
      path: '/subskrypcje',
      label: 'Subskrypcje',
      // a calendar with a repeat arrow
      icon: [
        'M8 3v3M16 3v3M4 9h16',
        'M20 12V6a1 1 0 0 0-1-1H5a1 1 0 0 0-1 1v13a1 1 0 0 0 1 1h7',
        'M15 17a3 3 0 1 0 1-2.2M15 13v2h2',
      ],
    },
    {
      path: '/oszczednosci',
      label: 'Oszczędności',
      // a growing sprout
      icon: [
        'M12 21v-9',
        'M12 12c0-4 3-7 8-7 0 4-3 7-8 7z',
        'M12 15c0-3-2.5-5.5-7-5.5 0 3 2.5 5.5 7 5.5z',
      ],
    },
  ];
}
