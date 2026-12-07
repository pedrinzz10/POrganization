import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { computed, DestroyRef, inject, Injectable, signal } from '@angular/core';
import { Router } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { environment } from '../../../environments/environment';
import { RespostaSessao, SessaoSalva, semAuth } from './auth-api';

const CHAVE = 'porg-session';
const LOCK = 'porg-refresh';
// Renova quando faltam menos de 60 s para o token expirar
const MARGEM_MS = 60_000;

// Mensagens em português para os códigos de erro da API de autenticação
const MENSAGENS: Record<string, string> = {
  invalid_credentials: 'E-mail ou senha incorretos.',
  email_not_confirmed: 'Confirme seu e-mail pelo link que enviamos antes de entrar.',
  too_many_attempts: 'Muitas tentativas. Aguarde um pouco e tente de novo.',
};

interface Problema {
  code?: string;
  detail?: string;
  errors?: { field?: string; message?: string }[];
}

function traduzir(error: unknown): Error {
  if (!(error instanceof HttpErrorResponse)) {
    return error instanceof Error ? error : new Error('Algo deu errado. Tente de novo.');
  }
  if (error.status === 0) {
    return new Error('Não foi possível falar com o servidor. Verifique sua conexão.');
  }
  const corpo = (error.error ?? {}) as Problema;
  if (corpo.code && MENSAGENS[corpo.code]) {
    return new Error(MENSAGENS[corpo.code]);
  }
  const campos = (corpo.errors ?? []).map((e) => e.message).filter((m): m is string => !!m);
  if (campos.length) {
    const texto = campos.join('; ');
    return new Error(texto.charAt(0).toUpperCase() + texto.slice(1));
  }
  return new Error(corpo.detail || 'Algo deu errado. Tente de novo.');
}

function formatoValido(s: unknown): s is SessaoSalva {
  const v = s as Partial<SessaoSalva> | null;
  return (
    typeof v === 'object' &&
    v !== null &&
    typeof v.accessToken === 'string' &&
    typeof v.refreshToken === 'string' &&
    typeof v.expiresAt === 'number' &&
    typeof v.user === 'object' &&
    v.user !== null
  );
}

/** Lê a sessão salva; um valor corrompido é apagado e conta como deslogado. */
function lerSalva(): SessaoSalva | null {
  let valor: string | null;
  try {
    valor = localStorage.getItem(CHAVE);
  } catch {
    return null;
  }
  if (!valor) {
    return null;
  }
  try {
    const sessao: unknown = JSON.parse(valor);
    if (formatoValido(sessao)) {
      return sessao;
    }
  } catch {
    // JSON inválido: cai na remoção abaixo
  }
  gravar(null);
  return null;
}

function gravar(sessao: SessaoSalva | null): void {
  try {
    if (sessao) {
      localStorage.setItem(CHAVE, JSON.stringify(sessao));
    } else {
      localStorage.removeItem(CHAVE);
    }
  } catch {
    // Sem localStorage (modo privado restrito): a sessão vale só nesta aba
  }
}

const valida = (s: SessaoSalva) => s.expiresAt - Date.now() >= MARGEM_MS;

const paraSessao = (r: RespostaSessao): SessaoSalva => ({
  accessToken: r.accessToken,
  expiresAt: Date.now() + r.expiresIn * 1000,
  refreshToken: r.refreshToken,
  user: r.user,
});

/**
 * Estado do login do app inteiro. É um singleton (providedIn: 'root'): qualquer componente
 * que lê session() ou isAuthenticated() atualiza sozinho quando o login muda.
 * A sessão fica em localStorage['porg-session'] e vale em todas as abas (evento storage).
 */
@Injectable({ providedIn: 'root' })
export class AuthService {
  private readonly http = inject(HttpClient);
  private readonly router = inject(Router);
  private readonly api = `${environment.apiUrl}/auth`;

  private readonly _session = signal<SessaoSalva | null>(lerSalva());
  // Renovação em andamento nesta aba, compartilhada entre requisições simultâneas
  private renovando: Promise<string | null> | null = null;
  // Muda a cada logout: uma renovação que termina depois dele não grava a sessão
  private geracao = 0;

  readonly session = this._session.asReadonly();
  readonly user = computed(() => this._session()?.user ?? null);
  readonly isAuthenticated = computed(() => this._session() !== null);
  readonly accessToken = computed(() => this._session()?.accessToken ?? null);

  /** A sessão salva é lida no construtor (síncrono); o guard ainda espera por isto. */
  readonly ready: Promise<void> = Promise.resolve();

  constructor() {
    // Outra aba entrou, renovou ou saiu: segue o que ficou salvo
    const aoMudarStorage = (e: StorageEvent) => {
      if (e.key !== CHAVE && e.key !== null) {
        return;
      }
      const salva = lerSalva();
      if (salva) {
        this._session.set(salva);
      } else if (this._session()) {
        this.geracao++;
        this._session.set(null);
        void this.router.navigate(['/login']);
      }
    };
    window.addEventListener('storage', aoMudarStorage);
    inject(DestroyRef).onDestroy(() => window.removeEventListener('storage', aoMudarStorage));
  }

  /**
   * Token válido para chamar a API. Faltando menos de 60 s para expirar, renova antes
   * (uma renovação por vez, entre requisições desta aba e entre abas).
   */
  async freshAccessToken(): Promise<string | null> {
    const atual = this._session();
    if (!atual) {
      return null;
    }
    if (valida(atual)) {
      return atual.accessToken;
    }
    this.renovando ??= this.renovar().finally(() => (this.renovando = null));
    return this.renovando;
  }

  async signIn(email: string, password: string): Promise<void> {
    try {
      const resposta = await firstValueFrom(
        this.http.post<RespostaSessao>(`${this.api}/login`, { email, password }, { context: semAuth() }),
      );
      this.salvar(paraSessao(resposta));
    } catch (e) {
      throw traduzir(e);
    }
  }

  /** Cria a conta. A API sempre pede a confirmação por e-mail antes do primeiro login. */
  async signUp(email: string, password: string): Promise<{ needsEmailConfirmation: boolean }> {
    try {
      await firstValueFrom(this.http.post(`${this.api}/signup`, { email, password }, { context: semAuth() }));
    } catch (e) {
      throw traduzir(e);
    }
    return { needsEmailConfirmation: true };
  }

  /** Confirma o e-mail pelo token do link (POST /api/auth/confirm). */
  async confirmEmail(token: string): Promise<void> {
    await this.postPublico('confirm', { token });
  }

  /** Pede outro e-mail de confirmação; a API responde igual exista ou não a conta. */
  async resendConfirmation(email: string): Promise<void> {
    await this.postPublico('resend-confirmation', { email });
  }

  /** Pede o link de redefinição de senha; a API responde igual exista ou não a conta. */
  async forgotPassword(email: string): Promise<void> {
    await this.postPublico('forgot', { email });
  }

  /** Troca a senha usando o token do link (POST /api/auth/reset). */
  async resetPassword(token: string, password: string): Promise<void> {
    await this.postPublico('reset', { token, password });
  }

  /** Sai na hora: apaga a sessão local e vai para /login; a API é avisada em segundo plano. */
  async signOut(): Promise<void> {
    const sessao = this._session();
    this.salvar(null);
    if (sessao) {
      this.avisarLogout(sessao.refreshToken);
    }
    await this.router.navigate(['/login']);
  }

  /** POST /api/auth/logout sem esperar a resposta; API fora ou token revogado não importam. */
  private avisarLogout(refreshToken: string): void {
    this.http
      .post(`${this.api}/logout`, { refreshToken }, { context: semAuth() })
      .subscribe({ error: () => undefined });
  }

  /** POST público em /api/auth/* (sem Bearer); o erro sai traduzido para português. */
  private async postPublico(caminho: string, corpo: object): Promise<void> {
    try {
      await firstValueFrom(this.http.post(`${this.api}/${caminho}`, corpo, { context: semAuth() }));
    } catch (e) {
      throw traduzir(e);
    }
  }

  private salvar(sessao: SessaoSalva | null): void {
    if (!sessao) {
      this.geracao++;
    }
    gravar(sessao);
    this._session.set(sessao);
  }

  /** Usa o par salvo por outra aba, se ainda válido. */
  private usarSalvaSeValida(): string | null {
    const salva = lerSalva();
    if (salva && valida(salva)) {
      this._session.set(salva);
      return salva.accessToken;
    }
    return null;
  }

  private async renovar(): Promise<string | null> {
    const jaRenovado = this.usarSalvaSeValida();
    if (jaRenovado) {
      return jaRenovado;
    }
    const locks = typeof navigator !== 'undefined' ? navigator.locks : undefined;
    // Com locks, só uma aba por vez renova: a API revoga a família se o mesmo refresh token vier duas vezes
    return locks ? locks.request(LOCK, () => this.renovarAgora()) : this.renovarAgora();
  }

  private async renovarAgora(): Promise<string | null> {
    // Relê dentro do lock: outra aba pode ter renovado enquanto esta esperava
    const jaRenovado = this.usarSalvaSeValida();
    if (jaRenovado) {
      return jaRenovado;
    }
    const base = lerSalva() ?? this._session();
    if (!base) {
      this._session.set(null);
      return null;
    }
    const geracao = this.geracao;
    try {
      const resposta = await firstValueFrom(
        this.http.post<RespostaSessao>(
          `${this.api}/refresh`,
          { refreshToken: base.refreshToken },
          { context: semAuth() },
        ),
      );
      if (geracao !== this.geracao) {
        // A sessão acabou enquanto renovava: descarta o par novo e revoga na API
        this.avisarLogout(resposta.refreshToken);
        return null;
      }
      const nova = paraSessao(resposta);
      this.salvar(nova);
      return nova.accessToken;
    } catch (e) {
      // Renovação recusada: a sessão acabou. Erro de rede não derruba o login.
      if (e instanceof HttpErrorResponse && e.status >= 400 && e.status < 500) {
        this.salvar(null);
        void this.router.navigate(['/login']);
        throw new Error('Sua sessão expirou. Entre de novo.');
      }
      throw e;
    }
  }
}
