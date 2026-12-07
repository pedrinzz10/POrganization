import { Location } from '@angular/common';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { MatSnackBar } from '@angular/material/snack-bar';
import { provideRouter, Router, withComponentInputBinding } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { environment } from '../../../../environments/environment';
import { authInterceptor } from '../../../core/auth/auth.interceptor';
import { ForgotPasswordComponent } from '../forgot-password/forgot-password.component';
import { LoginComponent } from '../login/login.component';
import { ResetPasswordComponent } from './reset-password.component';

const RESET = `${environment.apiUrl}/auth/reset`;
const TOKEN = 'tok-reset-1';

async function esperar() {
  for (let i = 0; i < 3; i++) {
    await new Promise((resolve) => setTimeout(resolve));
  }
}

describe('ResetPasswordComponent (V06 CA3)', () => {
  let httpMock: HttpTestingController;
  let router: Router;
  let location: Location;
  let snackBar: { open: ReturnType<typeof vi.fn> };
  let spiesDeConsole: ReturnType<typeof vi.spyOn>[];

  beforeEach(() => {
    localStorage.clear();
    snackBar = { open: vi.fn() };
    spiesDeConsole = (['log', 'info', 'debug', 'warn', 'error'] as const).map((metodo) =>
      vi.spyOn(console, metodo).mockImplementation(() => undefined),
    );
    TestBed.configureTestingModule({
      providers: [
        provideRouter(
          [
            { path: 'redefinir-senha', component: ResetPasswordComponent },
            { path: 'login', component: LoginComponent },
            { path: 'esqueci-senha', component: ForgotPasswordComponent },
          ],
          withComponentInputBinding(),
        ),
        provideHttpClient(withInterceptors([authInterceptor])),
        provideHttpClientTesting(),
        { provide: MatSnackBar, useValue: snackBar },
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

  async function preencherSenhas(harness: RouterTestingHarness, senha: string, confirmacao: string) {
    const element = harness.routeNativeElement as HTMLElement;
    const inputs = element.querySelectorAll<HTMLInputElement>('input[type="password"]');
    expect(inputs.length, 'esperava dois campos input[type="password"]').toBeGreaterThanOrEqual(2);
    inputs[0].value = senha;
    inputs[0].dispatchEvent(new Event('input'));
    inputs[1].value = confirmacao;
    inputs[1].dispatchEvent(new Event('input'));
    await harness.fixture.whenStable();
  }

  function botaoEnviar(harness: RouterTestingHarness) {
    const element = harness.routeNativeElement as HTMLElement;
    const btn = element.querySelector<HTMLButtonElement>('button[type="submit"]');
    expect(btn, 'esperava um botão button[type="submit"]').not.toBeNull();
    return btn!;
  }

  async function enviar(harness: RouterTestingHarness) {
    const element = harness.routeNativeElement as HTMLElement;
    const form = element.querySelector('form');
    expect(form, 'esperava um <form> na tela').not.toBeNull();
    form!.dispatchEvent(new Event('submit'));
    await esperar();
  }

  // V06 T3 (CA3): validação das duas senhas + limite de 72 bytes em UTF-8
  it('só habilita o botão com as duas senhas iguais, com 8+ caracteres (letra e número) e até 72 bytes em UTF-8', async () => {
    const harness = await RouterTestingHarness.create(`/redefinir-senha?token=${TOKEN}`);
    await harness.fixture.whenStable();

    expect(botaoEnviar(harness).disabled).toBe(true);

    // Senhas diferentes
    await preencherSenhas(harness, 'novaSenha1', 'novaSenha2');
    expect(botaoEnviar(harness).disabled).toBe(true);

    // Menos de 8 caracteres
    await preencherSenhas(harness, 'curta1', 'curta1');
    expect(botaoEnviar(harness).disabled).toBe(true);

    // Sem número
    await preencherSenhas(harness, 'semnumero', 'semnumero');
    expect(botaoEnviar(harness).disabled).toBe(true);

    // Sem letra
    await preencherSenhas(harness, '12345678', '12345678');
    expect(botaoEnviar(harness).disabled).toBe(true);

    // Acima de 72 bytes em UTF-8: 37 letras 'á' (74 bytes) + '1' (1 byte) = 75 bytes
    const setentaECincoBytes = `${'á'.repeat(37)}1`;
    await preencherSenhas(harness, setentaECincoBytes, setentaECincoBytes);
    expect(botaoEnviar(harness).disabled).toBe(true);

    // 36 letras 'á' (72 bytes) + '1' (1 byte) = 73 bytes
    const setentaETresBytes = `${'á'.repeat(36)}1`;
    await preencherSenhas(harness, setentaETresBytes, setentaETresBytes);
    expect(botaoEnviar(harness).disabled).toBe(true);

    // 72 bytes exatos em UTF-8 multibyte: 35 letras 'á' (70 bytes) + '12' (2 bytes) = 72 bytes
    const setentaEDoisBytesMultibyte = `${'á'.repeat(35)}12`;
    await preencherSenhas(harness, setentaEDoisBytesMultibyte, setentaEDoisBytesMultibyte);
    expect(botaoEnviar(harness).disabled).toBe(false);

    // 72 bytes exatos em ASCII
    const setentaEDoisBytesAscii = `${'a'.repeat(71)}1`;
    await preencherSenhas(harness, setentaEDoisBytesAscii, setentaEDoisBytesAscii);
    expect(botaoEnviar(harness).disabled).toBe(false);

    // Senha comum válida
    await preencherSenhas(harness, 'novaSenha1', 'novaSenha1');
    expect(botaoEnviar(harness).disabled).toBe(false);
  });

  // V06 T3 (CA3): 204 → navega para /login com aviso 'Senha alterada' e sem token na URL
  it('com senhas iguais e fortes e resposta 204: envia POST /api/auth/reset, navega para /login com aviso "Senha alterada" e remove o token da URL', async () => {
    const harness = await RouterTestingHarness.create(`/redefinir-senha?token=${TOKEN}`);
    await harness.fixture.whenStable();

    await preencherSenhas(harness, 'novaSenha1', 'novaSenha1');
    await enviar(harness);

    const req = httpMock.expectOne(RESET);
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual({ token: TOKEN, password: 'novaSenha1' });
    expect(req.request.headers.has('Authorization')).toBe(false);
    req.flush(null, { status: 204, statusText: 'No Content' });
    await esperar();
    await harness.fixture.whenStable();

    expect(router.url.split('?')[0]).toBe('/login');
    expect(location.path()).not.toContain(TOKEN);
    expect(location.path()).not.toContain('token=');
    garantirTokenForaDoConsole(TOKEN);

    const avisouNoSnackBar = snackBar.open.mock.calls.some(
      ([mensagem]) => typeof mensagem === 'string' && mensagem.includes('Senha alterada'),
    );
    const avisouNaTela = (harness.routeNativeElement?.textContent ?? '').includes('Senha alterada');
    expect(avisouNoSnackBar || avisouNaTela, 'esperava o aviso "Senha alterada" no snackbar ou na tela /login').toBe(
      true,
    );
  });

  // V06 T3 (CA3): 400 → mostra erro e link para pedir outro e-mail, sem token na URL
  it('com resposta 400: mostra mensagem de erro, link para /esqueci-senha e não deixa o token na URL', async () => {
    const harness = await RouterTestingHarness.create(`/redefinir-senha?token=${TOKEN}`);
    await harness.fixture.whenStable();

    await preencherSenhas(harness, 'novaSenha1', 'novaSenha1');
    await enviar(harness);

    const req = httpMock.expectOne(RESET);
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
    expect(router.url.split('?')[0]).toBe('/redefinir-senha');
    expect(element.textContent).toContain('Link inválido ou expirado');
    expect(element.querySelector('a[href="/esqueci-senha"]'), 'esperava link para /esqueci-senha').not.toBeNull();
    expect(location.path()).not.toContain(TOKEN);
    expect(location.path()).not.toContain('token=');
    garantirTokenForaDoConsole(TOKEN);
  });

  // V06 CA3 / CA4: acesso sem ?token=
  it('sem ?token= na URL: não chama /api/auth/reset, oferece link para /esqueci-senha e não permite enviar', async () => {
    const harness = await RouterTestingHarness.create('/redefinir-senha');
    await esperar();
    await harness.fixture.whenStable();

    httpMock.expectNone(RESET);
    const element = harness.routeNativeElement as HTMLElement;
    expect(router.url).toBe('/redefinir-senha');
    expect(element.querySelector('a[href="/esqueci-senha"]'), 'esperava link para /esqueci-senha').not.toBeNull();
    const submit = element.querySelector<HTMLButtonElement>('button[type="submit"]');
    if (submit) {
      expect(submit.disabled).toBe(true);
    }
  });
});
