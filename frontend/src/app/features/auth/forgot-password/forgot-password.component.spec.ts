import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { environment } from '../../../../environments/environment';
import { authInterceptor } from '../../../core/auth/auth.interceptor';
import { ForgotPasswordComponent } from './forgot-password.component';

const FORGOT = `${environment.apiUrl}/auth/forgot`;
const MENSAGEM_GENERICA = 'Se houver uma conta com este e-mail, enviamos um link.';

async function esperar() {
  for (let i = 0; i < 3; i++) {
    await new Promise((resolve) => setTimeout(resolve));
  }
}

describe('ForgotPasswordComponent (V06 CA2)', () => {
  let fixture: ComponentFixture<ForgotPasswordComponent>;
  let element: HTMLElement;
  let httpMock: HttpTestingController;

  beforeEach(async () => {
    localStorage.clear();
    await TestBed.configureTestingModule({
      imports: [ForgotPasswordComponent],
      providers: [
        provideRouter([]),
        provideHttpClient(withInterceptors([authInterceptor])),
        provideHttpClientTesting(),
      ],
    }).compileComponents();

    httpMock = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(ForgotPasswordComponent);
    element = fixture.nativeElement;
    await fixture.whenStable();
  });

  afterEach(() => {
    localStorage.clear();
    try {
      httpMock.verify();
    } finally {
      TestBed.resetTestingModule();
    }
  });

  async function preencherEmail(email: string) {
    const input = element.querySelector<HTMLInputElement>('input[type="email"]');
    expect(input, 'esperava um campo input[type="email"]').not.toBeNull();
    input!.value = email;
    input!.dispatchEvent(new Event('input'));
    await fixture.whenStable();
  }

  function botaoEnviar() {
    const btn = element.querySelector<HTMLButtonElement>('button[type="submit"]');
    expect(btn, 'esperava um botão button[type="submit"]').not.toBeNull();
    return btn!;
  }

  async function enviar() {
    const form = element.querySelector('form');
    expect(form, 'esperava um <form> na tela').not.toBeNull();
    form!.dispatchEvent(new Event('submit'));
    await esperar();
  }

  it('desabilita o envio enquanto o e-mail for inválido e habilita com e-mail válido', async () => {
    expect(botaoEnviar().disabled).toBe(true);

    await preencherEmail('nao-e-email');
    expect(botaoEnviar().disabled).toBe(true);

    await preencherEmail('pedro@x.com');
    expect(botaoEnviar().disabled).toBe(false);
  });

  // V06 T2 (CA2)
  it('envia pedro@x.com para POST /api/auth/forgot e mostra a mensagem genérica', async () => {
    await preencherEmail('pedro@x.com');
    await enviar();

    const req = httpMock.expectOne(FORGOT);
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual({ email: 'pedro@x.com' });
    expect(req.request.headers.has('Authorization')).toBe(false);
    req.flush(
      { message: 'Se houver uma conta com este e-mail, enviaremos um link para redefinir a senha.' },
      { status: 202, statusText: 'Accepted' },
    );
    await esperar();
    await fixture.whenStable();

    expect(element.textContent).toContain(MENSAGEM_GENERICA);
  });

  // V06 CA2 (anti-enumeração): erro ou falha da API mostra a mesma mensagem genérica
  it.each([
    {
      caso: '500 da API',
      responder: (req: ReturnType<HttpTestingController['expectOne']>) =>
        req.flush(
          { type: 'about:blank', title: 'Erro interno', status: 500, detail: 'Erro interno.' },
          { status: 500, statusText: 'Internal Server Error' },
        ),
    },
    {
      caso: '400 da API',
      responder: (req: ReturnType<HttpTestingController['expectOne']>) =>
        req.flush(
          { type: 'about:blank', title: 'Requisição inválida', status: 400, detail: 'Inválido.' },
          { status: 400, statusText: 'Bad Request' },
        ),
    },
    {
      caso: 'falha de rede',
      responder: (req: ReturnType<HttpTestingController['expectOne']>) =>
        req.error(new ProgressEvent('error')),
    },
  ])('mostra a mesma mensagem genérica quando ocorre $caso', async ({ responder }) => {
    await preencherEmail('pedro@x.com');
    await enviar();

    const req = httpMock.expectOne(FORGOT);
    responder(req);
    await esperar();
    await fixture.whenStable();

    expect(element.textContent).toContain(MENSAGEM_GENERICA);
  });
});
