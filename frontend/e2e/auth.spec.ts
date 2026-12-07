import { expect, Page, test } from '@playwright/test';

const API = 'http://localhost:8080/api';

/** Espera o Angular terminar o boot e o roteamento inicial (inclusive o authGuard). */
async function abrirSemSessao(page: Page, url: string) {
  await page.goto(url);
  await page.locator('app-root > :not(router-outlet)').first().waitFor();
}

// V06 T4 (CA4)
test('sem sessão, /login tem o link "Esqueci minha senha" que abre /esqueci-senha', async ({ page }) => {
  await abrirSemSessao(page, '/login');

  const link = page.getByRole('link', { name: 'Esqueci minha senha' });
  await expect(link).toBeVisible();
  await link.click();

  await expect(page).toHaveURL('/esqueci-senha');
});

// V06 T4 (CA4)
test('sem sessão, /confirmar-email e /redefinir-senha abrem sem redirecionar para /login', async ({ page }) => {
  await page.route(`${API}/auth/confirm`, (route) => route.fulfill({ status: 204 }));

  await abrirSemSessao(page, '/confirmar-email');
  await expect(page).toHaveURL(/\/confirmar-email/);

  await abrirSemSessao(page, '/confirmar-email?token=tok-e2e-confirm');
  await expect(page).toHaveURL(/\/confirmar-email/);
  await expect(page.getByText('E-mail confirmado')).toBeVisible();
  expect(page.url()).not.toContain('tok-e2e-confirm');

  await abrirSemSessao(page, '/redefinir-senha');
  await expect(page).toHaveURL(/\/redefinir-senha/);

  await abrirSemSessao(page, '/redefinir-senha?token=tok-e2e-reset');
  await expect(page).toHaveURL(/\/redefinir-senha/);
});

// V06 CA2 e CA3 ponta a ponta (com a API de auth mockada)
test('fluxo sem sessão: /esqueci-senha mostra mensagem genérica e /redefinir-senha leva para /login com aviso', async ({
  page,
}) => {
  await page.route(`${API}/auth/forgot`, (route) =>
    route.fulfill({
      status: 202,
      json: { message: 'Se houver uma conta com este e-mail, enviaremos um link para redefinir a senha.' },
    }),
  );
  await page.route(`${API}/auth/reset`, (route) => route.fulfill({ status: 204 }));

  await abrirSemSessao(page, '/esqueci-senha');
  await expect(page).toHaveURL(/\/esqueci-senha/);
  await page.locator('input[type="email"]').fill('pedro@x.com');
  await page.locator('button[type="submit"]').click();
  await expect(page.getByText('Se houver uma conta com este e-mail, enviamos um link.')).toBeVisible();

  await abrirSemSessao(page, '/redefinir-senha?token=tok-e2e-reset');
  await expect(page).toHaveURL(/\/redefinir-senha/);
  const camposSenha = page.locator('input[type="password"]');
  await camposSenha.nth(0).fill('novaSenha1');
  await camposSenha.nth(1).fill('novaSenha1');
  await page.locator('button[type="submit"]').click();

  await expect(page).toHaveURL(/\/login/);
  await expect(page.getByText('Senha alterada')).toBeVisible();
  expect(page.url()).not.toContain('tok-e2e-reset');
});
