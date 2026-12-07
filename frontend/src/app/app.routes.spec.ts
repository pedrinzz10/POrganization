import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter, withComponentInputBinding } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { routes } from './app.routes';
import { AuthService } from './core/auth/auth.service';

describe('rotas do app', () => {
  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter(routes),
        {
          provide: AuthService,
          useValue: {
            ready: Promise.resolve(),
            isAuthenticated: signal(true),
            user: signal({ email: 'pedro@teste.com' }),
            signOut: vi.fn(),
          },
        },
      ],
    });
  });

  // B09 T3 (CA3)
  it('a raiz / redireciona para /hoje', async () => {
    const harness = await RouterTestingHarness.create();
    await harness.navigateByUrl('/');
    expect(TestBed.inject(Router).url).toBe('/hoje');
  });

  it('rota desconhecida volta para /hoje', async () => {
    const harness = await RouterTestingHarness.create();
    await harness.navigateByUrl('/nao-existe');
    expect(TestBed.inject(Router).url).toBe('/hoje');
  });
});

describe('rotas públicas de autenticação sem sessão (V06 CA4)', () => {
  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter(routes, withComponentInputBinding()),
        provideHttpClient(),
        provideHttpClientTesting(),
        {
          provide: AuthService,
          useValue: {
            ready: Promise.resolve(),
            isAuthenticated: signal(false),
            user: signal(null),
            signOut: vi.fn(),
            confirmEmail: vi.fn().mockResolvedValue(undefined),
            resendConfirmation: vi.fn().mockResolvedValue(undefined),
            forgotPassword: vi.fn().mockResolvedValue(undefined),
            resetPassword: vi.fn().mockResolvedValue(undefined),
          },
        },
      ],
    });
  });

  it.each(['/confirmar-email', '/esqueci-senha', '/redefinir-senha'])(
    '%s abre sem estar logado (não redireciona para /login)',
    async (rota) => {
      const harness = await RouterTestingHarness.create();
      await harness.navigateByUrl(rota);
      expect(TestBed.inject(Router).url).toBe(rota);
    },
  );
});
