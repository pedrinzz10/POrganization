import { Routes } from '@angular/router';
import { authGuard } from './core/auth/auth.guard';

// Cada tela é carregada só quando acessada (loadComponent). As seções logadas são filhas
// do ShellComponent (barra + menu), e o guard protege todas de uma vez.
export const routes: Routes = [
  {
    path: 'login',
    title: 'Entrar · POrganization',
    loadComponent: () =>
      import('./features/auth/login/login.component').then((m) => m.LoginComponent),
  },
  {
    path: 'cadastro',
    title: 'Criar conta · POrganization',
    loadComponent: () =>
      import('./features/auth/signup/signup.component').then((m) => m.SignupComponent),
  },
  // Telas abertas pelos links dos e-mails: públicas, sem o authGuard
  {
    path: 'confirmar-email',
    title: 'Confirmar e-mail · POrganization',
    loadComponent: () =>
      import('./features/auth/confirm-email/confirm-email.component').then((m) => m.ConfirmEmailComponent),
  },
  {
    path: 'esqueci-senha',
    title: 'Esqueci minha senha · POrganization',
    loadComponent: () =>
      import('./features/auth/forgot-password/forgot-password.component').then((m) => m.ForgotPasswordComponent),
  },
  {
    path: 'redefinir-senha',
    title: 'Criar senha nova · POrganization',
    loadComponent: () =>
      import('./features/auth/reset-password/reset-password.component').then((m) => m.ResetPasswordComponent),
  },
  {
    path: '',
    canActivate: [authGuard],
    loadComponent: () => import('./layout/shell/shell.component').then((m) => m.ShellComponent),
    children: [
      { path: '', pathMatch: 'full', redirectTo: 'hoje' },
      {
        path: 'hoje',
        title: 'Hoje · POrganization',
        loadComponent: () => import('./features/today/today.page').then((m) => m.TodayPage),
      },
      {
        path: 'compromissos',
        title: 'Compromissos · POrganization',
        loadComponent: () =>
          import('./features/commitments/commitments.page').then((m) => m.CommitmentsPage),
      },
      {
        path: 'tarefas',
        title: 'Tarefas · POrganization',
        loadComponent: () => import('./features/tasks/tasks.page').then((m) => m.TasksPage),
      },
      {
        path: 'estudos',
        title: 'Estudos · POrganization',
        loadComponent: () => import('./features/studies/studies.page').then((m) => m.StudiesPage),
      },
      {
        path: 'financas',
        title: 'Finanças · POrganization',
        loadComponent: () => import('./features/finance/finance.page').then((m) => m.FinancePage),
        loadChildren: () =>
          import('./features/finance/finance.routes').then((m) => m.FINANCE_ROUTES),
      },
      {
        path: 'estatisticas',
        title: 'Estatísticas · POrganization',
        loadComponent: () => import('./features/stats/stats.page').then((m) => m.StatsPage),
      },
      {
        path: 'configuracoes',
        title: 'Configurações · POrganization',
        loadComponent: () =>
          import('./features/settings/settings.page').then((m) => m.SettingsPage),
      },
    ],
  },
  { path: '**', redirectTo: 'hoje' },
];
