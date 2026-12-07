import { HttpClient, provideHttpClient, withInterceptors } from '@angular/common/http';
import {
  HttpTestingController,
  provideHttpClientTesting,
  TestRequest,
} from '@angular/common/http/testing';
import { createEnvironmentInjector, EnvironmentInjector } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import {
  ActivatedRouteSnapshot,
  Router,
  RouterStateSnapshot,
  UrlTree,
  provideRouter,
} from '@angular/router';
import { environment } from '../../../environments/environment';
import { SKIP_AUTH } from './auth-api';
import { authGuard } from './auth.guard';
import { authInterceptor } from './auth.interceptor';
import { AuthService } from './auth.service';

const API = environment.apiUrl;
const LOGIN = `${API}/auth/login`;
const SIGNUP = `${API}/auth/signup`;
const CONFIRM = `${API}/auth/confirm`;
const RESEND_CONFIRMATION = `${API}/auth/resend-confirmation`;
const FORGOT = `${API}/auth/forgot`;
const RESET = `${API}/auth/reset`;
const REFRESH = `${API}/auth/refresh`;
const LOGOUT = `${API}/auth/logout`;
const CHAVE = 'porg-session';

const AGORA = new Date('2026-12-06T12:00:00Z').getTime();
const USUARIO = { id: '00000000-0000-4000-8000-000000000001', email: 'pedro@teste.com' };

/** O que fica em localStorage['porg-session']; expiresAt em milissegundos, na escala de Date.now(). */
interface SessaoSalva {
  accessToken: string;
  expiresAt: number;
  refreshToken: string;
  user: { id: string; email: string };
}

const sessao = (accessToken: string, refreshToken: string, expiraEmMs: number): SessaoSalva => ({
  accessToken,
  expiresAt: AGORA + expiraEmMs,
  refreshToken,
  user: USUARIO,
});

const salvar = (s: SessaoSalva) => localStorage.setItem(CHAVE, JSON.stringify(s));
const lerSalva = (): SessaoSalva | null => {
  const valor = localStorage.getItem(CHAVE);
  return valor ? (JSON.parse(valor) as SessaoSalva) : null;
};

/** Corpo de /api/auth/login e /api/auth/refresh (AuthSessionController da V03). */
const respostaDaApi = (accessToken: string, refreshToken: string) => ({
  accessToken,
  expiresIn: 900,
  refreshToken,
  user: USUARIO,
});

/** ProblemDetail do GlobalExceptionHandler, com o code que a V03 acrescenta. */
const problema = (status: number, code: string, detail: string) => ({
  type: 'about:blank',
  title: 'Erro',
  status,
  detail,
  code,
});

const QUINZE_MIN = 15 * 60_000;

// Só o Date é falso: promessas e setTimeout(0) andam de verdade, então esperar() deixa
// as renovações e o HttpClient avançarem até a próxima requisição.
async function esperar() {
  for (let i = 0; i < 3; i++) {
    await new Promise((resolve) => setTimeout(resolve));
  }
}

function definirLocks(valor: unknown) {
  Object.defineProperty(navigator, 'locks', { value: valor, configurable: true, writable: true });
}

/**
 * navigator.locks falso e exclusivo: um pedido só roda depois que o anterior soltou o lock.
 * Registra se o lock está preso e o que estava salvo no momento em que foi solto.
 */
function instalarLocks(antesDeEntrar?: () => void) {
  const estado = { segurando: false, salvaAoSoltar: null as string | null };
  let fila: Promise<unknown> = Promise.resolve();
  const request = vi.fn((nome: string, ...resto: unknown[]) => {
    const callback = resto[resto.length - 1] as (lock: { name: string; mode: string }) => unknown;
    const vez = fila.then(async () => {
      antesDeEntrar?.();
      estado.segurando = true;
      try {
        return await callback({ name: nome, mode: 'exclusive' });
      } finally {
        estado.salvaAoSoltar = localStorage.getItem(CHAVE);
        estado.segurando = false;
      }
    });
    fila = vez.catch(() => undefined);
    return vez;
  });
  definirLocks({ request });
  return { request, estado };
}

function configurar() {
  TestBed.configureTestingModule({
    providers: [
      provideRouter([]),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
    ],
  });
  const router = TestBed.inject(Router);
  const navigate = vi.spyOn(router, 'navigate').mockResolvedValue(true);
  const navigateByUrl = vi.spyOn(router, 'navigateByUrl').mockResolvedValue(true);
  // Aceita router.navigate(['/login']) ou router.navigateByUrl('/login')
  const foiParaLogin = () =>
    navigate.mock.calls.some(
      ([comandos]) => router.serializeUrl(router.createUrlTree(comandos)) === '/login',
    ) ||
    navigateByUrl.mock.calls.some(
      ([url]) => (typeof url === 'string' ? url : router.serializeUrl(url as UrlTree)) === '/login',
    );
  return {
    httpMock: TestBed.inject(HttpTestingController),
    http: TestBed.inject(HttpClient),
    foiParaLogin,
  };
}

async function criarServico() {
  const service = TestBed.inject(AuthService);
  await service.ready;
  return service;
}

/**
 * Marca a promessa como tratada (o await de depois continua falhando se ela rejeitar), para uma
 * rejeição antes do expect não virar "unhandled rejection" e sujar o resultado de outro teste.
 */
function semRejeicaoSolta<T>(promessa: Promise<T>): Promise<T> {
  promessa.catch(() => undefined);
  return promessa;
}

/** Encerrar a sessão pode (ou não) avisar a API; se avisou, responde 204. */
function responderLogoutSePedido(httpMock: HttpTestingController) {
  httpMock
    .match(LOGOUT)
    .forEach((req) => req.flush(null, { status: 204, statusText: 'No Content' }));
}

describe('AuthService (sessão pela API)', () => {
  let httpMock: HttpTestingController;
  let http: HttpClient;
  let foiParaLogin: () => boolean;

  beforeEach(() => {
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(AGORA);
    localStorage.clear();
    // Nenhum teste fala com a rede de verdade: o HttpClient de teste não usa fetch
    vi.stubGlobal('fetch', vi.fn().mockRejectedValue(new Error('rede bloqueada no teste')));
    ({ httpMock, http, foiParaLogin } = configurar());
  });

  afterEach(() => {
    Reflect.deleteProperty(navigator, 'locks');
    vi.unstubAllGlobals();
    vi.useRealTimers();
    localStorage.clear();
    try {
      httpMock.verify();
    } finally {
      // Se o verify falhar, o próximo teste ainda começa com um TestBed limpo
      TestBed.resetTestingModule();
    }
  });

  describe('signIn e recarregar a página (CA1)', () => {
    // V05 T1 (CA1)
    it('signIn faz POST /api/auth/login e salva a sessão em localStorage["porg-session"]', async () => {
      const service = await criarServico();
      expect(service.isAuthenticated()).toBe(false);

      const entrar = semRejeicaoSolta(service.signIn('pedro@teste.com', 'segredo123'));
      await esperar();

      const req = httpMock.expectOne(LOGIN);
      expect(req.request.method).toBe('POST');
      expect(req.request.body).toEqual({ email: 'pedro@teste.com', password: 'segredo123' });
      req.flush(respostaDaApi('access-1', 'refresh-1'));
      await entrar;

      expect(lerSalva()).toMatchObject({
        accessToken: 'access-1',
        refreshToken: 'refresh-1',
        expiresAt: AGORA + 900_000,
        user: USUARIO,
      });
      expect(service.isAuthenticated()).toBe(true);
      expect(service.user()).toEqual(USUARIO);
      expect(service.accessToken()).toBe('access-1');
    });

    // V05 T1 (CA1)
    it('um AuthService novo com a sessão já salva resolve ready com o usuário, sem chamar a API', async () => {
      salvar(sessao('access-salvo', 'refresh-salvo', 10 * 60_000));

      const service = await criarServico();

      expect(service.isAuthenticated()).toBe(true);
      expect(service.user()).toEqual(USUARIO);
      expect(service.accessToken()).toBe('access-salvo');
    });

    // V05 T1 (CA1): ao recarregar, a sessão salva é lida antes do guard decidir
    it('ao recarregar com sessão salva, o guard libera a rota', async () => {
      salvar(sessao('access-salvo', 'refresh-salvo', 10 * 60_000));

      const resultado = await TestBed.runInInjectionContext(() =>
        authGuard({} as ActivatedRouteSnapshot, { url: '/hoje' } as RouterStateSnapshot),
      );

      expect(resultado).toBe(true);
    });
  });

  describe('renovação recusada (CA3)', () => {
    // V05 T3 (CA3)
    it('refresh respondendo 401 apaga porg-session, desloga e vai para /login', async () => {
      salvar(sessao('access-velho', 'refresh-velho', 30_000));
      const service = await criarServico();

      const token = service.freshAccessToken().catch(() => null);
      await esperar();

      const req = httpMock.expectOne(REFRESH);
      expect(req.request.method).toBe('POST');
      expect(req.request.body).toEqual({ refreshToken: 'refresh-velho' });
      req.flush(
        problema(
          401,
          'invalid_refresh_token',
          'Sessão inválida ou expirada. Faça login novamente.',
        ),
        {
          status: 401,
          statusText: 'Unauthorized',
        },
      );
      await esperar();
      responderLogoutSePedido(httpMock);
      await token;
      await esperar();

      expect(localStorage.getItem(CHAVE)).toBeNull();
      expect(service.isAuthenticated()).toBe(false);
      expect(foiParaLogin()).toBe(true);
    });
  });

  describe('erros da API em português (CA5)', () => {
    // O detail da API é diferente de propósito: a tela mostra as mensagens de hoje do app
    const casos = [
      {
        code: 'invalid_credentials',
        status: 401,
        detail: 'E-mail ou senha incorretos (texto da API).',
        mensagem: 'E-mail ou senha incorretos.',
      },
      {
        code: 'email_not_confirmed',
        status: 403,
        detail: 'Confirme seu e-mail antes de entrar.',
        mensagem: 'Confirme seu e-mail pelo link que enviamos antes de entrar.',
      },
      {
        code: 'too_many_attempts',
        status: 429,
        detail: 'Muitas tentativas de login. Tente novamente mais tarde.',
        mensagem: 'Muitas tentativas. Aguarde um pouco e tente de novo.',
      },
    ];

    // V05 T5 (CA5)
    it.each(casos)(
      'code $code → signIn rejeita com "$mensagem" e não guarda sessão',
      async (caso) => {
        const service = await criarServico();

        const resultado = service.signIn('pedro@teste.com', 'segredo123').catch((e: unknown) => e);
        await esperar();
        httpMock.expectOne(LOGIN).flush(problema(caso.status, caso.code, caso.detail), {
          status: caso.status,
          statusText: 'Erro',
          headers: caso.status === 429 ? { 'Retry-After': '900' } : {},
        });
        const erro = await resultado;

        expect(erro).toBeInstanceOf(Error);
        expect((erro as Error).message).toBe(caso.mensagem);
        expect(localStorage.getItem(CHAVE)).toBeNull();
        expect(service.isAuthenticated()).toBe(false);
      },
    );
  });

  describe('cadastro pela API (ação da V05, sem critério próprio)', () => {
    it('signUp faz POST /api/auth/signup, não cria sessão e pede a confirmação do e-mail', async () => {
      const service = await criarServico();

      const cadastro = semRejeicaoSolta(service.signUp('novo@teste.com', 'senha1234'));
      await esperar();
      const req = httpMock.expectOne(SIGNUP);
      expect(req.request.method).toBe('POST');
      expect(req.request.body).toEqual({ email: 'novo@teste.com', password: 'senha1234' });
      req.flush(
        { message: 'Se o e-mail puder ser usado, enviaremos as instruções para ele.' },
        { status: 202, statusText: 'Accepted' },
      );

      expect(await cadastro).toEqual({ needsEmailConfirmation: true });
      expect(localStorage.getItem(CHAVE)).toBeNull();
      expect(service.isAuthenticated()).toBe(false);
    });

    it('signUp mostra em português o erro de validação da API', async () => {
      const service = await criarServico();

      const resultado = service.signUp('novo@teste.com', 'semnumero').catch((e: unknown) => e);
      await esperar();
      httpMock.expectOne(SIGNUP).flush(
        {
          ...problema(400, 'validation', 'Um ou mais campos são inválidos.'),
          errors: [
            { field: 'password', message: 'a senha deve ter ao menos uma letra e um número' },
          ],
        },
        { status: 400, statusText: 'Bad Request' },
      );
      const erro = await resultado;

      expect(erro).toBeInstanceOf(Error);
      expect((erro as Error).message).not.toContain('Http failure');
      expect((erro as Error).message.toLowerCase()).toContain(
        'a senha deve ter ao menos uma letra e um número',
      );
    });
  });

  describe('signOut (CA6)', () => {
    // V05 T6 (CA6)
    it('com a API fora do ar, apaga a sessão e vai para /login mesmo assim', async () => {
      salvar(sessao('access-atual', 'refresh-atual', 10 * 60_000));
      const service = await criarServico();

      const sair = semRejeicaoSolta(service.signOut());
      await esperar();
      httpMock.expectOne(LOGOUT).error(new ProgressEvent('error'));

      await expect(sair).resolves.toBeUndefined();
      expect(localStorage.getItem(CHAVE)).toBeNull();
      expect(service.isAuthenticated()).toBe(false);
      expect(foiParaLogin()).toBe(true);
    });

    // V05 T6 (CA6)
    it('com a API no ar, POST /api/auth/logout leva o refreshToken (sem Bearer)', async () => {
      salvar(sessao('access-atual', 'refresh-atual', 10 * 60_000));
      const service = await criarServico();

      const sair = semRejeicaoSolta(service.signOut());
      await esperar();
      const req = httpMock.expectOne(LOGOUT);
      expect(req.request.method).toBe('POST');
      expect(req.request.body).toEqual({ refreshToken: 'refresh-atual' });
      expect(req.request.headers.has('Authorization')).toBe(false);
      req.flush(null, { status: 204, statusText: 'No Content' });
      await sair;

      expect(localStorage.getItem(CHAVE)).toBeNull();
      expect(service.isAuthenticated()).toBe(false);
      expect(foiParaLogin()).toBe(true);
    });
  });

  describe('várias abas (CA8)', () => {
    // V05 T8 (CA8)
    it('sessão quase expirada em memória e localStorage com par mais novo de outra aba: usa o salvo sem chamar /refresh', async () => {
      definirLocks(undefined);
      salvar(sessao('access-velho', 'refresh-velho', 30_000));
      const service = await criarServico();
      expect(service.accessToken()).toBe('access-velho');

      // Outra aba renovou e gravou; o evento storage ainda não chegou aqui
      salvar(sessao('access-outra-aba', 'refresh-outra-aba', QUINZE_MIN));

      const token = semRejeicaoSolta(service.freshAccessToken());
      await esperar();

      httpMock.expectNone(REFRESH);
      expect(await token).toBe('access-outra-aba');
      expect(service.accessToken()).toBe('access-outra-aba');
    });

    // V05 T8 (CA8)
    it('com navigator.locks, renova dentro de request("porg-refresh") e grava o par novo antes de soltar o lock', async () => {
      const locks = instalarLocks();
      salvar(sessao('access-velho', 'refresh-velho', 30_000));
      const service = await criarServico();

      const token = semRejeicaoSolta(service.freshAccessToken());
      await esperar();

      expect(locks.request).toHaveBeenCalled();
      expect(locks.request.mock.calls.every(([nome]) => nome === 'porg-refresh')).toBe(true);
      const req = httpMock.expectOne(REFRESH);
      expect(locks.estado.segurando).toBe(true);
      expect(req.request.body).toEqual({ refreshToken: 'refresh-velho' });
      req.flush(respostaDaApi('access-novo', 'refresh-novo'));

      expect(await token).toBe('access-novo');
      expect(locks.estado.segurando).toBe(false);
      expect(JSON.parse(locks.estado.salvaAoSoltar ?? 'null')).toMatchObject({
        accessToken: 'access-novo',
        refreshToken: 'refresh-novo',
      });
    });

    // V05 T8 (CA8)
    it('com navigator.locks, relê o localStorage já dentro do lock e usa o par que outra aba gravou enquanto esperava', async () => {
      let outraAbaJaRenovou = false;
      const locks = instalarLocks(() => {
        // A outra aba segurava o lock, renovou e gravou antes de soltar
        if (!outraAbaJaRenovou) {
          outraAbaJaRenovou = true;
          salvar(sessao('access-outra-aba', 'refresh-outra-aba', QUINZE_MIN));
        }
      });
      salvar(sessao('access-velho', 'refresh-velho', 30_000));
      const service = await criarServico();

      const token = semRejeicaoSolta(service.freshAccessToken());
      await esperar();

      expect(locks.request).toHaveBeenCalledWith('porg-refresh', expect.anything());
      httpMock.expectNone(REFRESH);
      expect(await token).toBe('access-outra-aba');
      expect(service.accessToken()).toBe('access-outra-aba');
    });

    // V05 T8 (CA8): sem a API de locks, cai na renovação única por aba
    it('sem navigator.locks, renovações simultâneas na mesma aba viram uma só chamada a /refresh', async () => {
      definirLocks(undefined);
      salvar(sessao('access-velho', 'refresh-velho', 30_000));
      const service = await criarServico();

      const tokens = semRejeicaoSolta(
        Promise.all([
          service.freshAccessToken(),
          service.freshAccessToken(),
          service.freshAccessToken(),
        ]),
      );
      await esperar();

      const reqs = httpMock.match(REFRESH);
      expect(reqs).toHaveLength(1);
      reqs[0].flush(respostaDaApi('access-novo', 'refresh-novo'));

      expect(await tokens).toEqual(['access-novo', 'access-novo', 'access-novo']);
      expect(lerSalva()).toMatchObject({
        accessToken: 'access-novo',
        refreshToken: 'refresh-novo',
      });
    });

    // V05 T8 (CA8): a API revoga a família se o mesmo refresh token for usado duas vezes
    it('duas abas renovando ao mesmo tempo fazem uma única chamada a /refresh e as duas ficam com o par novo', async () => {
      instalarLocks();
      salvar(sessao('access-velho', 'refresh-velho', 30_000));
      const abaA = await criarServico();
      const injetorDaAbaB = createEnvironmentInjector(
        [AuthService],
        TestBed.inject(EnvironmentInjector),
      );
      const abaB = injetorDaAbaB.get(AuthService);
      await abaB.ready;
      expect(abaB).not.toBe(abaA);

      const tokenA = semRejeicaoSolta(abaA.freshAccessToken());
      const tokenB = semRejeicaoSolta(abaB.freshAccessToken());
      await esperar();

      const reqs = httpMock.match(REFRESH);
      expect(reqs).toHaveLength(1);
      expect(reqs[0].request.body).toEqual({ refreshToken: 'refresh-velho' });
      reqs[0].flush(respostaDaApi('access-novo', 'refresh-novo'));
      await esperar();

      // A segunda aba não reusa o refresh-velho (que derrubaria a família inteira)
      httpMock.expectNone(REFRESH);
      expect(await tokenA).toBe('access-novo');
      expect(await tokenB).toBe('access-novo');
      expect(abaA.isAuthenticated()).toBe(true);
      expect(abaB.isAuthenticated()).toBe(true);
      expect(lerSalva()).toMatchObject({
        accessToken: 'access-novo',
        refreshToken: 'refresh-novo',
      });
      injetorDaAbaB.destroy();
    });

    // V05 T8 (CA8)
    it('evento storage com sessão nova de outra aba: isAuthenticated vira true com o usuário dela', async () => {
      const service = await criarServico();
      expect(service.isAuthenticated()).toBe(false);

      const nova = JSON.stringify(sessao('access-outra-aba', 'refresh-outra-aba', QUINZE_MIN));
      localStorage.setItem(CHAVE, nova);
      window.dispatchEvent(
        new StorageEvent('storage', {
          key: CHAVE,
          oldValue: null,
          newValue: nova,
          storageArea: localStorage,
        }),
      );

      expect(service.isAuthenticated()).toBe(true);
      expect(service.user()).toEqual(USUARIO);
    });

    // V05 T8 (CA8)
    it('evento storage com sessão nova de outra aba: o próximo Bearer usa a sessão nova', async () => {
      salvar(sessao('access-desta-aba', 'refresh-desta-aba', 10 * 60_000));
      const service = await criarServico();

      const antiga = localStorage.getItem(CHAVE);
      const nova = JSON.stringify(sessao('access-outra-aba', 'refresh-outra-aba', QUINZE_MIN));
      localStorage.setItem(CHAVE, nova);
      window.dispatchEvent(
        new StorageEvent('storage', {
          key: CHAVE,
          oldValue: antiga,
          newValue: nova,
          storageArea: localStorage,
        }),
      );
      expect(service.accessToken()).toBe('access-outra-aba');

      http.get(`${API}/tarefas`).subscribe();
      await esperar();

      const req = httpMock.expectOne(`${API}/tarefas`);
      expect(req.request.headers.get('Authorization')).toBe('Bearer access-outra-aba');
      req.flush([]);
      httpMock.expectNone(REFRESH);
    });

    // V05 T8 (CA8)
    it('logout em outra aba (porg-session removida): esta aba encerra a sessão', async () => {
      salvar(sessao('access-atual', 'refresh-atual', 10 * 60_000));
      const service = await criarServico();
      expect(service.isAuthenticated()).toBe(true);

      const antiga = localStorage.getItem(CHAVE);
      localStorage.removeItem(CHAVE);
      window.dispatchEvent(
        new StorageEvent('storage', {
          key: CHAVE,
          oldValue: antiga,
          newValue: null,
          storageArea: localStorage,
        }),
      );
      await esperar();
      responderLogoutSePedido(httpMock);
      await esperar();

      expect(service.isAuthenticated()).toBe(false);
      expect(service.accessToken()).toBeNull();
      expect(foiParaLogin()).toBe(true);
    });
  });

  describe('revisão: renovação que termina depois do logout (CA6)', () => {
    /** Toda gravação de porg-session a partir daqui; o espião é solto no fim do teste. */
    function vigiarGravacoes() {
      const setItem = vi.spyOn(Storage.prototype, 'setItem');
      onTestFinished(() => setItem.mockRestore());
      return () => setItem.mock.calls.filter(([chave]) => chave === CHAVE);
    }

    /** Sessão perto de expirar e um POST /api/auth/refresh ainda sem resposta. */
    async function renovacaoPendente() {
      salvar(sessao('access-velho', 'refresh-velho', 30_000));
      const service = await criarServico();
      semRejeicaoSolta(service.freshAccessToken());
      await esperar();
      const refresh = httpMock.expectOne(REFRESH);
      expect(refresh.request.body).toEqual({ refreshToken: 'refresh-velho' });
      return { service, refresh };
    }

    async function sairNestaAba(service: AuthService) {
      const sair = semRejeicaoSolta(service.signOut());
      await esperar();
      responderLogoutSePedido(httpMock);
      await sair;
    }

    function sairEmOutraAba() {
      const antiga = localStorage.getItem(CHAVE);
      localStorage.removeItem(CHAVE);
      window.dispatchEvent(
        new StorageEvent('storage', {
          key: CHAVE,
          oldValue: antiga,
          newValue: null,
          storageArea: localStorage,
        }),
      );
    }

    /** A API responde o refresh com um par novo depois que a sessão já acabou. */
    async function responderRefreshAtrasado(refresh: TestRequest) {
      refresh.flush(respostaDaApi('access-novo', 'refresh-novo'));
      await esperar();
      // Descartar o par novo pode (ou não) avisar a API com o refresh-novo
      responderLogoutSePedido(httpMock);
      await esperar();
    }

    const comESemLocks = [
      { modo: 'sem navigator.locks', preparar: () => definirLocks(undefined) },
      { modo: 'com navigator.locks', preparar: () => void instalarLocks() },
    ];

    // V05 revisão, achado 2 (CA6)
    it.each(comESemLocks)(
      'signOut nesta aba ($modo): o refresh que responde depois não grava sessão nem desfaz o logout',
      async ({ preparar }) => {
        preparar();
        const { service, refresh } = await renovacaoPendente();

        await sairNestaAba(service);
        expect(localStorage.getItem(CHAVE)).toBeNull();
        expect(service.isAuthenticated()).toBe(false);
        const gravacoes = vigiarGravacoes();

        await responderRefreshAtrasado(refresh);

        expect(gravacoes()).toEqual([]);
        expect(localStorage.getItem(CHAVE)).toBeNull();
        expect(service.isAuthenticated()).toBe(false);
        expect(service.accessToken()).toBeNull();
      },
    );

    // V05 revisão, achado 2 (CA6 e CA8)
    it.each(comESemLocks)(
      'logout em outra aba ($modo): o refresh que responde depois não grava sessão nem desfaz o logout',
      async ({ preparar }) => {
        preparar();
        const { service, refresh } = await renovacaoPendente();

        sairEmOutraAba();
        await esperar();
        expect(service.isAuthenticated()).toBe(false);
        const gravacoes = vigiarGravacoes();

        await responderRefreshAtrasado(refresh);

        expect(gravacoes()).toEqual([]);
        expect(localStorage.getItem(CHAVE)).toBeNull();
        expect(service.isAuthenticated()).toBe(false);
        expect(service.accessToken()).toBeNull();
      },
    );
  });

  describe('revisão: signOut não espera a API (CA6)', () => {
    // V05 revisão, achado 3 (CA6)
    it('com o POST /api/auth/logout sem resposta, a sessão já foi apagada e o app já foi para /login', async () => {
      salvar(sessao('access-atual', 'refresh-atual', 10 * 60_000));
      const service = await criarServico();

      const sair = semRejeicaoSolta(service.signOut());
      await esperar();

      // O POST continua saindo, com o refresh token
      const logout = httpMock.expectOne(LOGOUT);
      expect(logout.request.body).toEqual({ refreshToken: 'refresh-atual' });
      // ...mas a tela não fica esperando a API responder
      expect(localStorage.getItem(CHAVE)).toBeNull();
      expect(service.isAuthenticated()).toBe(false);
      expect(foiParaLogin()).toBe(true);

      logout.flush(null, { status: 204, statusText: 'No Content' });
      await sair;
    });
  });

  describe('revisão: porg-session corrompida', () => {
    const semCampo = (campo: keyof SessaoSalva) => {
      const s: Partial<SessaoSalva> = sessao('access-x', 'refresh-x', QUINZE_MIN);
      delete s[campo];
      return JSON.stringify(s);
    };

    const corrompidas = [
      { caso: 'JSON inválido', valor: '{' },
      { caso: 'JSON sem os campos', valor: '{}' },
      { caso: 'sem accessToken', valor: semCampo('accessToken') },
      { caso: 'sem refreshToken', valor: semCampo('refreshToken') },
      { caso: 'sem expiresAt', valor: semCampo('expiresAt') },
    ];

    // V05 revisão, achado 5
    it.each(corrompidas)(
      'ao abrir o app com $caso: não lança, começa deslogado e remove a chave',
      async ({ valor }) => {
        localStorage.setItem(CHAVE, valor);

        expect(() => TestBed.inject(AuthService)).not.toThrow();
        const service = await criarServico();

        expect(service.isAuthenticated()).toBe(false);
        expect(service.user()).toBeNull();
        expect(service.accessToken()).toBeNull();
        expect(localStorage.getItem(CHAVE)).toBeNull();
      },
    );

    // V05 revisão, achado 5
    it.each(corrompidas)(
      'evento storage com $caso: não lança, desloga e remove a chave',
      async ({ valor }) => {
        salvar(sessao('access-atual', 'refresh-atual', 10 * 60_000));
        const service = await criarServico();
        expect(service.isAuthenticated()).toBe(true);
        // Exceção num listener não sobe pelo dispatchEvent: o jsdom a manda para o evento error
        const erros: unknown[] = [];
        const coletar = (e: ErrorEvent) => erros.push(e.error ?? e.message);
        window.addEventListener('error', coletar);
        onTestFinished(() => window.removeEventListener('error', coletar));

        const antiga = localStorage.getItem(CHAVE);
        localStorage.setItem(CHAVE, valor);
        window.dispatchEvent(
          new StorageEvent('storage', {
            key: CHAVE,
            oldValue: antiga,
            newValue: valor,
            storageArea: localStorage,
          }),
        );
        await esperar();
        responderLogoutSePedido(httpMock);
        await esperar();

        expect(erros).toEqual([]);
        expect(service.isAuthenticated()).toBe(false);
        expect(service.accessToken()).toBeNull();
        expect(localStorage.getItem(CHAVE)).toBeNull();
      },
    );
  });

  describe('confirmação de e-mail e recuperação de senha (V06)', () => {
    it('confirmEmail faz POST /api/auth/confirm com { token } e traduz erro 400 do ProblemDetail', async () => {
      const service = await criarServico();

      const ok = semRejeicaoSolta(service.confirmEmail('tok-1'));
      await esperar();
      const reqOk = httpMock.expectOne(CONFIRM);
      expect(reqOk.request.method).toBe('POST');
      expect(reqOk.request.body).toEqual({ token: 'tok-1' });
      reqOk.flush(null, { status: 204, statusText: 'No Content' });
      await expect(ok).resolves.toBeUndefined();

      const falha = service.confirmEmail('tok-expirado').catch((e: unknown) => e);
      await esperar();
      httpMock.expectOne(CONFIRM).flush(
        {
          type: 'about:blank',
          title: 'Requisição inválida',
          status: 400,
          detail: 'Um ou mais campos são inválidos.',
          errors: [{ field: 'token', message: 'Link inválido ou expirado.' }],
        },
        { status: 400, statusText: 'Bad Request' },
      );
      const erro = await falha;
      expect(erro).toBeInstanceOf(Error);
      expect((erro as Error).message).toContain('Link inválido ou expirado');
    });

    it('resendConfirmation faz POST /api/auth/resend-confirmation com { email }', async () => {
      const service = await criarServico();

      const reenvio = semRejeicaoSolta(service.resendConfirmation('pedro@teste.com'));
      await esperar();
      const req = httpMock.expectOne(RESEND_CONFIRMATION);
      expect(req.request.method).toBe('POST');
      expect(req.request.body).toEqual({ email: 'pedro@teste.com' });
      req.flush(
        { message: 'Se o e-mail puder ser usado, enviaremos as instruções para ele.' },
        { status: 202, statusText: 'Accepted' },
      );
      await expect(reenvio).resolves.toBeUndefined();
    });

    it('forgotPassword faz POST /api/auth/forgot com { email }', async () => {
      const service = await criarServico();

      const pedido = semRejeicaoSolta(service.forgotPassword('pedro@teste.com'));
      await esperar();
      const req = httpMock.expectOne(FORGOT);
      expect(req.request.method).toBe('POST');
      expect(req.request.body).toEqual({ email: 'pedro@teste.com' });
      req.flush(
        { message: 'Se houver uma conta com este e-mail, enviaremos um link para redefinir a senha.' },
        { status: 202, statusText: 'Accepted' },
      );
      await expect(pedido).resolves.toBeUndefined();
    });

    it('resetPassword faz POST /api/auth/reset com { token, password } e traduz erro 400 do ProblemDetail', async () => {
      const service = await criarServico();

      const ok = semRejeicaoSolta(service.resetPassword('tok-reset', 'novaSenha1'));
      await esperar();
      const reqOk = httpMock.expectOne(RESET);
      expect(reqOk.request.method).toBe('POST');
      expect(reqOk.request.body).toEqual({ token: 'tok-reset', password: 'novaSenha1' });
      reqOk.flush(null, { status: 204, statusText: 'No Content' });
      await expect(ok).resolves.toBeUndefined();

      const falha = service.resetPassword('tok-invalido', 'novaSenha1').catch((e: unknown) => e);
      await esperar();
      httpMock.expectOne(RESET).flush(
        {
          type: 'about:blank',
          title: 'Requisição inválida',
          status: 400,
          detail: 'Um ou mais campos são inválidos.',
          errors: [{ field: 'token', message: 'Link inválido ou expirado.' }],
        },
        { status: 400, statusText: 'Bad Request' },
      );
      const erro = await falha;
      expect(erro).toBeInstanceOf(Error);
      expect((erro as Error).message).toContain('Link inválido ou expirado');
    });

    const chamadasPublicas = [
      {
        nome: 'confirmEmail',
        url: CONFIRM,
        executar: (s: AuthService) => s.confirmEmail('tok-1'),
      },
      {
        nome: 'resendConfirmation',
        url: RESEND_CONFIRMATION,
        executar: (s: AuthService) => s.resendConfirmation('pedro@teste.com'),
      },
      {
        nome: 'forgotPassword',
        url: FORGOT,
        executar: (s: AuthService) => s.forgotPassword('pedro@teste.com'),
      },
      {
        nome: 'resetPassword',
        url: RESET,
        executar: (s: AuthService) => s.resetPassword('tok-1', 'novaSenha1'),
      },
    ];

    it.each(chamadasPublicas)(
      '$nome usa SKIP_AUTH, sai sem Bearer mesmo com sessão ativa e 401 não chama signOut',
      async ({ url, executar }) => {
        salvar(sessao('access-atual', 'refresh-atual', 10 * 60_000));
        const service = await criarServico();
        const signOut = vi.spyOn(service, 'signOut');

        const chamada = executar(service).catch((e: unknown) => e);
        await esperar();

        const req = httpMock.expectOne(url);
        expect(req.request.context.get(SKIP_AUTH)).toBe(true);
        expect(req.request.headers.has('Authorization')).toBe(false);
        req.flush(problema(401, 'unauthorized', 'Não autenticado.'), {
          status: 401,
          statusText: 'Unauthorized',
        });
        await chamada;
        await esperar();

        expect(signOut).not.toHaveBeenCalled();
        expect(service.isAuthenticated()).toBe(true);
        expect(localStorage.getItem(CHAVE)).not.toBeNull();
      },
    );
  });
});
