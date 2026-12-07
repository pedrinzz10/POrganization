import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { environment } from '../../../../environments/environment';
import { authInterceptor } from '../../../core/auth/auth.interceptor';
import { SignupComponent } from './signup.component';

const SIGNUP = `${environment.apiUrl}/auth/signup`;
const RESEND = `${environment.apiUrl}/auth/resend-confirmation`;

async function esperar() {
  for (let i = 0; i < 3; i++) {
    await new Promise((resolve) => setTimeout(resolve));
  }
}

describe('SignupComponent (V06)', () => {
  let fixture: ComponentFixture<SignupComponent>;
  let element: HTMLElement;
  let httpMock: HttpTestingController;

  beforeEach(async () => {
    localStorage.clear();
    await TestBed.configureTestingModule({
      imports: [SignupComponent],
      providers: [
        provideRouter([]),
        provideHttpClient(withInterceptors([authInterceptor])),
        provideHttpClientTesting(),
      ],
    }).compileComponents();

    httpMock = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(SignupComponent);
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

  async function preencher(email: string, senha: string, confirmacao = senha) {
    const campoEmail = element.querySelector<HTMLInputElement>('input[type="email"]')!;
    const camposSenha = element.querySelectorAll<HTMLInputElement>('input[type="password"]');
    campoEmail.value = email;
    campoEmail.dispatchEvent(new Event('input'));
    camposSenha[0].value = senha;
    camposSenha[0].dispatchEvent(new Event('input'));
    camposSenha[1].value = confirmacao;
    camposSenha[1].dispatchEvent(new Event('input'));
    await fixture.whenStable();
  }

  const botaoCriar = () => element.querySelector<HTMLButtonElement>('button[type="submit"]')!;

  it('valida o limite de 72 bytes em UTF-8 na senha (37 "á" + "1" desabilita; 72 bytes exatos habilita)', async () => {
    const setentaECincoBytes = `${'á'.repeat(37)}1`;
    await preencher('pedro@x.com', setentaECincoBytes);
    expect(botaoCriar().disabled).toBe(true);

    const setentaEDoisBytes = `${'á'.repeat(35)}12`;
    await preencher('pedro@x.com', setentaEDoisBytes);
    expect(botaoCriar().disabled).toBe(false);
  });

  // Ação da V06: na tela de cadastro, depois de enviar, mensagem de confirmar o e-mail com botão de reenviar
  it('depois de enviar o cadastro, mostra botão para reenviar a confirmação e chama POST /api/auth/resend-confirmation', async () => {
    await preencher('pedro@x.com', 'novaSenha1');
    element.querySelector('form')!.dispatchEvent(new Event('submit'));
    await esperar();

    const signupReq = httpMock.expectOne(SIGNUP);
    expect(signupReq.request.body).toEqual({ email: 'pedro@x.com', password: 'novaSenha1' });
    signupReq.flush(
      { message: 'Se o e-mail puder ser usado, enviaremos as instruções para ele.' },
      { status: 202, statusText: 'Accepted' },
    );
    await esperar();
    await fixture.whenStable();

    const botaoReenviar = Array.from(element.querySelectorAll<HTMLButtonElement>('button')).find((b) =>
      /reenviar/i.test(b.textContent ?? ''),
    );
    expect(botaoReenviar, 'esperava um botão de reenviar confirmação após o cadastro').toBeTruthy();

    botaoReenviar!.click();
    await esperar();

    const resendReq = httpMock.expectOne(RESEND);
    expect(resendReq.request.method).toBe('POST');
    expect(resendReq.request.body).toEqual({ email: 'pedro@x.com' });
    expect(resendReq.request.headers.has('Authorization')).toBe(false);
    resendReq.flush(
      { message: 'Se o e-mail puder ser usado, enviaremos as instruções para ele.' },
      { status: 202, statusText: 'Accepted' },
    );
    await esperar();
    await fixture.whenStable();
  });
});
