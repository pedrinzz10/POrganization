import { Location } from '@angular/common';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter, Router, withComponentInputBinding } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { environment } from '../../../../environments/environment';
import { authInterceptor } from '../../../core/auth/auth.interceptor';
import { ConfirmEmailComponent } from './confirm-email.component';

const API = `${environment.apiUrl}/auth`;
const CONFIRM = `${API}/confirm`;
const RESEND = `${API}/resend-confirmation`;

@Component({ template: '<p>Tela de login</p>' })
class LoginStubComponent {}

async function esperar() {
  for (let i = 0; i < 3; i++) {
    await new Promise((resolve) => setTimeout(resolve));
  }
}

describe('ConfirmEmailComponent (V06 CA1)', () => {
  let httpMock: HttpTestingController;
  let router: Router;
  let location: Location;
  let spiesDeConsole: ReturnType<typeof vi.spyOn>[];

  beforeEach(() => {
    localStorage.clear();
    spiesDeConsole = (['log', 'info', 'debug', 'warn', 'error'] as const).map((metodo) =>
      vi.spyOn(console, metodo).mockImplementation(() => undefined),
    );
    TestBed.configureTestingModule({
      providers: [
        provideRouter(
          [
            { path: 'confirmar-email', component: ConfirmEmailComponent },
            { path: 'login', component: LoginStubComponent },
          ],
          withComponentInputBinding(),
        ),
        provideHttpClient(withInterceptors([authInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    httpMock = TestBed.inject(HttpTestingController);
    router = TestBed.inject(Router);
    location = TestBed.inject(Location);
  });

  afterEach(() => {
    vi.restoreAllMocks();
    localStorage.clear();
    try {
      httpMock.verify();
    } finally {
      TestBed.resetTestingModule();
    }
  });

  function garantirTokenForaDoConsole(token: string) {
    const todasChamadas = spiesDeConsole.flatMap((s) => s.mock.calls).flat();
    const texto = todasChamadas.map((arg) => (typeof arg === 'string' ? arg : JSON.stringify(arg))).join(' ');
    expect(texto).not.toContain(token);
  }

  // V06 T1 (CA1)
  it('com token "abc" e resposta 204: envia POST /api/auth/confirm, mostra "E-mail confirmado", oferece ida para /login e remove o token da URL', async () => {
    const harness = await RouterTestingHarness.create('/confirmar-email?token=abc');
    await esperar();

    const req = httpMock.expectOne(CONFIRM);
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual({ token: 'abc' });
    expect(req.request.headers.has('Authorization')).toBe(false);
    req.flush(null, { status: 204, statusText: 'No Content' });
    await esperar();
    await harness.fixture.whenStable();

    const element = harness.routeNativeElement as HTMLElement;
    expect(element.textContent).toContain('E-mail confirmado');
    expect(location.path()).not.toContain('abc');
    expect(location.path()).not.toContain('token=');
    garantirTokenForaDoConsole('abc');

    const irParaLogin =
      element.querySelector<HTMLElement>('a[href="/login"]') ??
      Array.from(element.querySelectorAll<HTMLElement>('a, button')).find((el) =>
        /entrar|login/i.test(el.textContent ?? ''),
      );
    expect(irParaLogin, 'esperava um botão ou link para /login').toBeTruthy();
    irParaLogin!.click();
    await harness.fixture.whenStable();
    expect(router.url).toBe('/login');
  });

  // V06 T1 (CA1)
  it('com token "abc" e resposta 400: mostra "Link inválido ou expirado", limpa a URL e permite reenviar a confirmação', async () => {
    const harness = await RouterTestingHarness.create('/confirmar-email?token=abc');
    await esperar();

    const req = httpMock.expectOne(CONFIRM);
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual({ token: 'abc' });
    req.flush(
      {
        type: 'about:blank',
        title: 'Requisição inválida',
        status: 400,
        detail: 'Um ou mais campos são inválidos.',
        errors: [{ field: 'token', message: 'Link inválido ou expirado.' }],
      },
      { status: 400, statusText: 'Bad Request' },
    );
    await esperar();
    await harness.fixture.whenStable();

    const element = harness.routeNativeElement as HTMLElement;
    expect(element.textContent).toContain('Link inválido ou expirado');
    expect(location.path()).not.toContain('abc');
    expect(location.path()).not.toContain('token=');
    garantirTokenForaDoConsole('abc');

    const campoEmail = element.querySelector<HTMLInputElement>('input[type="email"]');
    const botaoReenviar =
      element.querySelector<HTMLButtonElement>('button[type="submit"]') ??
      Array.from(element.querySelectorAll<HTMLButtonElement>('button')).find((b) =>
        /reenviar/i.test(b.textContent ?? ''),
      );
    expect(campoEmail, 'esperava um campo de e-mail para reenviar a confirmação').not.toBeNull();
    expect(botaoReenviar, 'esperava um botão para reenviar a confirmação').toBeTruthy();

    campoEmail!.value = 'pedro@x.com';
    campoEmail!.dispatchEvent(new Event('input'));
    await harness.fixture.whenStable();

    const form = campoEmail!.closest('form');
    if (form) {
      form.dispatchEvent(new Event('submit'));
    } else {
      botaoReenviar!.click();
    }
    await esperar();

    const resend = httpMock.expectOne(RESEND);
    expect(resend.request.method).toBe('POST');
    expect(resend.request.body).toEqual({ email: 'pedro@x.com' });
    expect(resend.request.headers.has('Authorization')).toBe(false);
    resend.flush(
      { message: 'Se o e-mail puder ser usado, enviaremos as instruções para ele.' },
      { status: 202, statusText: 'Accepted' },
    );
    await esperar();
    await harness.fixture.whenStable();

    expect(element.querySelector('[role="status"]')?.textContent?.trim().length ?? 0).toBeGreaterThan(0);
  });

  // V06 CA1 / CA4: acesso direto sem ?token=
  it('sem ?token= na URL: não chama /api/auth/confirm, mostra "Link inválido ou expirado" e o campo de reenvio', async () => {
    const harness = await RouterTestingHarness.create('/confirmar-email');
    await esperar();
    await harness.fixture.whenStable();

    httpMock.expectNone(CONFIRM);
    const element = harness.routeNativeElement as HTMLElement;
    expect(element.textContent).toContain('Link inválido ou expirado');
    expect(element.querySelector('input[type="email"]')).not.toBeNull();
  });
});
