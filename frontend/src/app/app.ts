import { ChangeDetectionStrategy, Component } from '@angular/core';
import { RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';

@Component({
  selector: 'app-root',
  imports: [RouterOutlet, RouterLink, RouterLinkActive],
  templateUrl: './app.html',
  styleUrl: './app.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class App {
  protected readonly tabs = [
    { path: '/wydatki', label: 'Wydatki' },
    { path: '/subskrypcje', label: 'Subskrypcje' },
    { path: '/oszczednosci', label: 'Oszczędności' },
  ];
}
