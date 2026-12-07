import { HttpContext, HttpContextToken } from '@angular/common/http';

/**
 * Marca as chamadas a /api/auth/* (login, cadastro, renovação e logout): o authInterceptor
 * não põe o Bearer nelas nem encerra a sessão quando uma delas responde 401.
 */
export const SKIP_AUTH = new HttpContextToken<boolean>(() => false);

/** Contexto para as chamadas públicas de /api/auth/*. */
export const semAuth = () => new HttpContext().set(SKIP_AUTH, true);

/** Usuário logado, como a API devolve em /api/auth/login e /api/auth/refresh. */
export interface UsuarioSessao {
  id: string;
  email: string;
}

/** Corpo de resposta de /api/auth/login e /api/auth/refresh. */
export interface RespostaSessao {
  accessToken: string;
  expiresIn: number;
  refreshToken: string;
  user: UsuarioSessao;
}

/** O que fica em localStorage['porg-session']; expiresAt em milissegundos (escala de Date.now()). */
export interface SessaoSalva {
  accessToken: string;
  expiresAt: number;
  refreshToken: string;
  user: UsuarioSessao;
}
