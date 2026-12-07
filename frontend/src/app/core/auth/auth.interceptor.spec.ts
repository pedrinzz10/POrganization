import { HttpClient, HttpContext, HttpErrorResponse, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { environment } from '../../../environments/environment';
import { SKIP_AUTH } from './auth-api';
import { authInterceptor } from './auth.interceptor';
import { AuthService } from './auth.service';

// O interceptor busca o token de forma assíncrona; espera ele chegar antes de conferir a requisição
const flush = () => new Promise((resolve) => setTimeout(resolve));

describe('authInterceptor', () => {
  let http: HttpClient;
  let httpMock: HttpTestingController;
  let auth: { freshAccessToken: ReturnType<typeof vi.fn>; signOut: ReturnType<typeof vi.fn> };

  beforeEach(() => {
    auth = { freshAccessToken: vi.fn().mockResolvedValue('token-de-teste'), signOut: vi.fn().mockResolvedValue(undefined) };
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([authInterceptor])),
        provideHttpClientTesting(),
        { provide: AuthService, useValue: auth },
      ],
    });
    http = TestBed.inject(HttpClient);
    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => httpMock.verify());

  // B08 T2 (CA2)
  it('manda o Bearer só para a API', async () => {
    http.get(`${environment.apiUrl}/me`).subscribe();
    http.get('https://outro.com/dados').subscribe();
    await flush();

    const api = httpMock.expectOne(`${environment.apiUrl}/me`);
    const outro = httpMock.expectOne('https://outro.com/dados');
    expect(api.request.headers.get('Authorization')).toBe('Bearer token-de-teste');
    expect(outro.request.headers.has('Authorization')).toBe(false);
    api.flush({});
    outro.flush({});
  });

  // B08 T2 (CA2): domínio que só começa igual à URL da API não recebe o token
  it('não confunde a API com um domínio parecido', async () => {
    const parecido = `${environment.apiUrl}.evil.test/x`;
    http.get(parecido).subscribe();
    await flush();

    const req = httpMock.expectOne(parecido);
    expect(req.request.headers.has('Authorization')).toBe(false);
    req.flush({});
  });

  it('sem sessão, chama a API sem Authorization', async () => {
    auth.freshAccessToken.mockResolvedValue(null);
    http.get(`${environment.apiUrl}/health`).subscribe();
    await flush();

    const req = httpMock.expectOne(`${environment.apiUrl}/health`);
    expect(req.request.headers.has('Authorization')).toBe(false);
    req.flush({});
  });

  // B08 T3 (CA3)
  it('401 da API faz logout uma vez e repassa o erro', async () => {
    const resposta = firstValueFrom(http.get(`${environment.apiUrl}/me`));
    await flush();

    httpMock.expectOne(`${environment.apiUrl}/me`).flush({}, { status: 401, statusText: 'Unauthorized' });

    await expect(resposta).rejects.toBeInstanceOf(HttpErrorResponse);
    expect(auth.signOut).toHaveBeenCalledTimes(1);
  });

  it('401 de outro domínio não desloga', async () => {
    const resposta = firstValueFrom(http.get('https://outro.com/dados'));
    await flush();

    httpMock.expectOne('https://outro.com/dados').flush({}, { status: 401, statusText: 'Unauthorized' });

    await expect(resposta).rejects.toBeInstanceOf(HttpErrorResponse);
    expect(auth.signOut).not.toHaveBeenCalled();
  });
});

const API = environment.apiUrl;
const REFRESH = `${API}/auth/refresh`;
const CHAVE = 'porg-session';
const AGORA = new Date('2026-12-06T12:00:00Z').getTime();
const USUARIO = { id: '00000000-0000-4000-8000-000000000001', email: 'pedro@teste.com' };

/** Sessão no formato de localStorage['porg-session']; expiresAt em milissegundos (escala de Date.now()). */
const salvarSessao = (accessToken: string, refreshToken: string, expiraEmMs: number) =>
  localStorage.setItem(CHAVE, JSON.stringify({ accessToken, expiresAt: AGORA + expiraEmMs, refreshToken, user: USUARIO }));

const respostaDaApi = (accessToken: string, refreshToken: string) => ({
  accessToken,
  expiresIn: 900,
  refreshToken,
  user: USUARIO,
});

const naoAutorizado = (code: string) => ({
  type: 'about:blank',
  title: 'Não autenticado',
  status: 401,
  detail: 'Não autenticado.',
  code,
});

describe('authInterceptor: rotas /api/auth/* (V05 CA4)', () => {
  let http: HttpClient;
  let httpMock: HttpTestingController;
  let auth: { freshAccessToken: ReturnType<typeof vi.fn>; signOut: ReturnType<typeof vi.fn> };

  beforeEach(() => {
    auth = { freshAccessToken: vi.fn().mockResolvedValue('token-de-teste'), signOut: vi.fn().mockResolvedValue(undefined) };
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([authInterceptor])),
        provideHttpClientTesting(),
        { provide: AuthService, useValue: auth },
      ],
    });
    http = TestBed.inject(HttpClient);
    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    try {
      httpMock.verify();
    } finally {
      // Se o verify falhar, o próximo teste ainda começa com um TestBed limpo
      TestBed.resetTestingModule();
    }
  });

  // V05 T4 (CA4)
  it('login e refresh marcados com SKIP_AUTH saem sem Authorization e o 401 deles não chama signOut; GET /api/me sai com Bearer', async () => {
    const publica = () => new HttpContext().set(SKIP_AUTH, true);
    const login = firstValueFrom(
      http.post(`${API}/auth/login`, { email: 'pedro@teste.com', password: 'errada123' }, { context: publica() }),
    );
    const refresh = firstValueFrom(http.post(REFRESH, { refreshToken: 'refresh-velho' }, { context: publica() }));
    http.get(`${API}/me`).subscribe();
    await flush();

    const reqLogin = httpMock.expectOne(`${API}/auth/login`);
    const reqRefresh = httpMock.expectOne(REFRESH);
    const reqMe = httpMock.expectOne(`${API}/me`);
    expect(reqLogin.request.headers.has('Authorization')).toBe(false);
    expect(reqRefresh.request.headers.has('Authorization')).toBe(false);
    expect(reqMe.request.headers.get('Authorization')).toBe('Bearer token-de-teste');

    reqLogin.flush(naoAutorizado('invalid_credentials'), { status: 401, statusText: 'Unauthorized' });
    reqRefresh.flush(naoAutorizado('invalid_refresh_token'), { status: 401, statusText: 'Unauthorized' });
    reqMe.flush({});

    // O erro chega inteiro a quem chamou (o AuthService lê o code dele)
    await expect(login).rejects.toMatchObject({ status: 401, error: { code: 'invalid_credentials' } });
    await expect(refresh).rejects.toMatchObject({ status: 401, error: { code: 'invalid_refresh_token' } });
    expect(auth.signOut).not.toHaveBeenCalled();
  });
});

// Várias voltas do event loop: deixa a renovação e o HttpClient avançarem até a próxima requisição
async function esperar() {
  for (let i = 0; i < 3; i++) {
    await flush();
  }
}

describe('authInterceptor com o AuthService de verdade (V05)', () => {
  let http: HttpClient;
  let httpMock: HttpTestingController;

  beforeEach(() => {
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(AGORA);
    localStorage.clear();
    // Nenhum teste fala com a rede de verdade: o HttpClient de teste não usa fetch
    vi.stubGlobal('fetch', vi.fn().mockRejectedValue(new Error('rede bloqueada no teste')));
    TestBed.configureTestingModule({
      providers: [provideRouter([]), provideHttpClient(withInterceptors([authInterceptor])), provideHttpClientTesting()],
    });
    vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);
    http = TestBed.inject(HttpClient);
    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    vi.unstubAllGlobals();
    vi.useRealTimers();
    localStorage.clear();
    try {
      httpMock.verify();
    } finally {
      TestBed.resetTestingModule();
    }
  });

  async function iniciarAuth() {
    const auth = TestBed.inject(AuthService);
    await auth.ready;
    return auth;
  }

  // V05 T2 (CA2)
  it('token a menos de 60 s de expirar: renova antes e a requisição sai com o token novo', async () => {
    salvarSessao('access-velho', 'refresh-velho', 30_000);
    await iniciarAuth();

    http.get(`${API}/me`).subscribe();
    await esperar();

    httpMock.expectNone(`${API}/me`);
    const refresh = httpMock.expectOne(REFRESH);
    expect(refresh.request.method).toBe('POST');
    expect(refresh.request.body).toEqual({ refreshToken: 'refresh-velho' });
    // A própria renovação é uma rota /api/auth/*: não leva o token que está vencendo
    expect(refresh.request.headers.has('Authorization')).toBe(false);
    refresh.flush(respostaDaApi('access-novo', 'refresh-novo'));
    await esperar();

    const me = httpMock.expectOne(`${API}/me`);
    expect(me.request.headers.get('Authorization')).toBe('Bearer access-novo');
    me.flush({});
    expect(JSON.parse(localStorage.getItem(CHAVE) ?? 'null')).toMatchObject({
      accessToken: 'access-novo',
      refreshToken: 'refresh-novo',
      expiresAt: AGORA + 900_000,
    });
  });

  // V05 T2 (CA2)
  it('três requisições simultâneas geram uma única chamada a /api/auth/refresh e saem com o token novo', async () => {
    salvarSessao('access-velho', 'refresh-velho', 30_000);
    await iniciarAuth();
    const urls = [`${API}/me`, `${API}/tarefas`, `${API}/compromissos`];

    urls.forEach((url) => http.get(url).subscribe());
    await esperar();

    const refreshes = httpMock.match(REFRESH);
    expect(refreshes).toHaveLength(1);
    urls.forEach((url) => httpMock.expectNone(url));
    refreshes[0].flush(respostaDaApi('access-novo', 'refresh-novo'));
    await esperar();

    for (const url of urls) {
      const req = httpMock.expectOne(url);
      expect(req.request.headers.get('Authorization')).toBe('Bearer access-novo');
      req.flush({});
    }
    httpMock.expectNone(REFRESH);
  });

  // V05 T2 (CA2): só renova perto de expirar, não a cada requisição
  it('com mais de 60 s de validade, não renova e usa o token atual', async () => {
    salvarSessao('access-atual', 'refresh-atual', 5 * 60_000);
    await iniciarAuth();

    http.get(`${API}/me`).subscribe();
    await esperar();

    httpMock.expectNone(REFRESH);
    const me = httpMock.expectOne(`${API}/me`);
    expect(me.request.headers.get('Authorization')).toBe('Bearer access-atual');
    me.flush({});
  });

  // V05 T4 (CA4): o AuthService marca as próprias chamadas a /api/auth/*
  it('o login feito com uma sessão aberta sai sem Authorization e o 401 dele não chama signOut', async () => {
    salvarSessao('access-atual', 'refresh-atual', 10 * 60_000);
    const auth = await iniciarAuth();
    const signOut = vi.spyOn(auth, 'signOut');

    const entrar = auth.signIn('pedro@teste.com', 'errada123').catch((e: unknown) => e);
    await esperar();

    const login = httpMock.expectOne(`${API}/auth/login`);
    expect(login.request.headers.has('Authorization')).toBe(false);
    login.flush(naoAutorizado('invalid_credentials'), { status: 401, statusText: 'Unauthorized' });
    await entrar;
    await esperar();

    expect(signOut).not.toHaveBeenCalled();
  });
});
