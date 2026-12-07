import { Page } from '@playwright/test';

// Mesma chave e formato que o AuthService usa: expiresAt em milissegundos (escala de Date.now())
const STORAGE_KEY = 'porg-session';

export const USUARIO_TESTE = { id: '00000000-0000-4000-8000-000000000001', email: 'pedro@teste.com' };

/**
 * Faz o app abrir "logado" sem passar pelo login: planta no localStorage uma sessão válida
 * por 1 hora (bem mais que os 60 s em que o app renova), então nenhuma renovação é pedida.
 */
export async function entrarComSessaoFalsa(page: Page): Promise<void> {
  const sessao = {
    accessToken: 'token-e2e',
    expiresAt: Date.now() + 60 * 60_000,
    refreshToken: 'refresh-e2e',
    user: USUARIO_TESTE,
  };
  await page.addInitScript(
    ([chave, valor]) => window.localStorage.setItem(chave, valor),
    [STORAGE_KEY, JSON.stringify(sessao)],
  );
}
