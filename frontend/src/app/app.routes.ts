import { Routes } from '@angular/router';
import { Placeholder } from './placeholder';

export const routes: Routes = [
  { path: '', pathMatch: 'full', redirectTo: 'wydatki' },
  { path: 'wydatki', component: Placeholder, data: { title: 'Wydatki', milestone: 3 }, title: 'Wydatki · Trzosik' },
  { path: 'subskrypcje', component: Placeholder, data: { title: 'Subskrypcje', milestone: 5 }, title: 'Subskrypcje · Trzosik' },
  { path: 'oszczednosci', component: Placeholder, data: { title: 'Oszczędności', milestone: 7 }, title: 'Oszczędności · Trzosik' },
  { path: '**', redirectTo: 'wydatki' },
];
