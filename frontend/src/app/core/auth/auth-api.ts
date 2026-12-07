import { HttpContextToken } from '@angular/common/http';

/**
 * Marca as chamadas a /api/auth/* (login, cadastro, renovação e logout): o authInterceptor
 * não põe o Bearer nelas nem encerra a sessão quando uma delas responde 401.
 *
 * Esqueleto da fase RED da V05: só a declaração que os testes usam.
 */
export const SKIP_AUTH = new HttpContextToken<boolean>(() => false);
