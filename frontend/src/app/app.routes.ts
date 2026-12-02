import { Routes } from '@angular/router';
import { Account } from './auth/account';
import { Code } from './auth/code';
import { stageGuard } from './auth/guards';
import { Invite } from './auth/invite';
import { Login } from './auth/login';
import { Setup } from './auth/setup';
import { TotpSetup } from './auth/totp-setup';
import { AssignPage } from './category/assign-page';
import { ImportPage } from './importing/import-page';
import { Placeholder } from './placeholder';
import { SpendingPage } from './spending/spending-page';
import { TransactionsPage } from './spending/transactions-page';

const app = stageGuard('AUTHENTICATED');

export const routes: Routes = [
  { path: '', pathMatch: 'full', redirectTo: 'wydatki' },
  { path: 'wydatki', component: SpendingPage, canActivate: [app], title: 'Wydatki · Trzosik' },
  {
    path: 'wydatki/lista',
    component: TransactionsPage,
    canActivate: [app],
    title: 'Transakcje · Trzosik',
  },
  {
    path: 'subskrypcje',
    component: Placeholder,
    canActivate: [app],
    data: { title: 'Subskrypcje', milestone: 5 },
    title: 'Subskrypcje · Trzosik',
  },
  {
    path: 'oszczednosci',
    component: Placeholder,
    canActivate: [app],
    data: { title: 'Oszczędności', milestone: 6 },
    title: 'Oszczędności · Trzosik',
  },
  { path: 'konto', component: Account, canActivate: [app], title: 'Konto · Trzosik' },
  { path: 'import', component: ImportPage, canActivate: [app], title: 'Import wyciągu · Trzosik' },
  {
    path: 'przypisz',
    component: AssignPage,
    canActivate: [app],
    title: 'Przypisz kategorie · Trzosik',
  },

  {
    path: 'logowanie',
    component: Login,
    canActivate: [stageGuard('ANONYMOUS')],
    title: 'Zaloguj się · Trzosik',
  },
  {
    path: 'logowanie/kod',
    component: Code,
    canActivate: [stageGuard('TOTP_REQUIRED')],
    title: 'Kod · Trzosik',
  },
  {
    path: 'logowanie/2fa',
    component: TotpSetup,
    canActivate: [stageGuard('TOTP_SETUP_REQUIRED')],
    title: 'Weryfikacja dwuetapowa · Trzosik',
  },
  { path: 'start', component: Setup, canActivate: [stageGuard('SETUP')], title: 'Witaj · Trzosik' },
  {
    path: 'zaproszenie/:token',
    component: Invite,
    canActivate: [stageGuard('ANONYMOUS', 'SETUP')],
    title: 'Zaproszenie · Trzosik',
  },

  { path: '**', redirectTo: 'wydatki' },
];
