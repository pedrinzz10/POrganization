import { expect, test } from '@playwright/test';
import { readdirSync, readFileSync } from 'node:fs';
import { join, relative, resolve } from 'node:path';
import { entrarComSessaoFalsa, USUARIO_TESTE } from './support/session';

const API = 'http://localhost:8080/api';

const SECOES = [
  { nome: 'Hoje', url: '/hoje' },
  { nome: 'Compromissos', url: '/compromissos' },
  { nome: 'Estudos', url: '/estudos' },
  { nome: 'Finanças', url: '/financas' },
  { nome: 'Estatísticas', url: '/estatisticas' },
  { nome: 'Configurações', url: '/configuracoes' },
];

test.beforeEach(async ({ page }) => {
  await entrarComSessaoFalsa(page);
});

// B09 T1 (CA1)
test('cada item do menu navega para a sua seção e fica destacado', async ({ page }) => {
  await page.goto('/hoje');
  const menu = page.getByRole('navigation', { name: 'Menu principal' });
  await expect(page.getByText(USUARIO_TESTE.email)).toBeVisible();

  for (const secao of SECOES) {
    const link = menu.getByRole('link', { name: secao.nome });
    await link.click();
    await expect(page).toHaveURL(secao.url);
    await expect(page.getByRole('heading', { level: 1, name: secao.nome })).toBeVisible();
    await expect(link).toHaveAttribute('aria-current', 'page');
    await expect(link).toHaveClass(/nav-item--ativo/);
    // Só o item atual fica destacado
    await expect(menu.locator('[aria-current="page"]')).toHaveCount(1);
  }
});

test('no computador o menu fica sempre aberto, sem botão de menu', async ({ page }) => {
  await page.setViewportSize({ width: 1280, height: 800 });
  await page.goto('/hoje');
  await expect(
    page.getByRole('navigation', { name: 'Menu principal' }).getByRole('link', { name: 'Estudos' }),
  ).toBeVisible();
  await expect(page.getByRole('button', { name: 'Abrir menu' })).toBeHidden();
});

// B09 T2 (CA2)
test('no celular o menu vira gaveta aberta pelo botão', async ({ page }) => {
  await page.setViewportSize({ width: 375, height: 800 });
  await page.goto('/hoje');
  const linkEstudos = page
    .getByRole('navigation', { name: 'Menu principal' })
    .getByRole('link', { name: 'Estudos' });

  await expect(linkEstudos).toBeHidden();
  await page.getByRole('button', { name: 'Abrir menu' }).click();
  await expect(linkEstudos).toBeVisible();

  // Escolher uma seção navega e fecha a gaveta
  await linkEstudos.click();
  await expect(page).toHaveURL('/estudos');
  await expect(linkEstudos).toBeHidden();
});

test('sem sessão, qualquer seção leva ao login', async ({ browser }) => {
  const page = await browser.newPage();
  await page.goto('/financas');
  await expect(page).toHaveURL('/login');
  await page.close();
});

// V05 T7 (CA7)
test('com a sessão porg-session plantada, o app abre em /hoje logado e chama a API com o token dela', async ({
  page,
}) => {
  const autorizacoes: string[] = [];
  page.on('request', (req) => {
    const url = req.url();
    if (url.startsWith(`${API}/`) && !url.startsWith(`${API}/auth/`)) {
      autorizacoes.push(req.headers()['authorization'] ?? '');
    }
  });

  await page.goto('/hoje');

  await expect(page).toHaveURL('/hoje');
  await expect(page.getByText(USUARIO_TESTE.email)).toBeVisible();
  const armazenado = await page.evaluate(() => ({
    sessao: window.localStorage.getItem('porg-session'),
    outrasChavesDeSessao: Object.keys(window.localStorage).filter((k) => k.startsWith('sb-')),
  }));
  expect(armazenado.sessao).not.toBeNull();
  expect(armazenado.outrasChavesDeSessao).toEqual([]);
  const { accessToken } = JSON.parse(armazenado.sessao!) as { accessToken: string };
  await expect.poll(() => autorizacoes.length).toBeGreaterThan(0);
  expect(autorizacoes).toEqual(autorizacoes.map(() => `Bearer ${accessToken}`));
});

function listarArquivos(pasta: string): string[] {
  return readdirSync(pasta, { withFileTypes: true }).flatMap((item) =>
    item.isDirectory() ? listarArquivos(join(pasta, item.name)) : [join(pasta, item.name)],
  );
}

// V05 T7 (CA7)
test('nenhum arquivo em frontend/src nem o frontend/package.json referencia supabase', () => {
  const raiz = resolve(__dirname, '..');
  const arquivos = [join(raiz, 'package.json'), ...listarArquivos(join(raiz, 'src'))];

  const comReferencia = arquivos.filter((arquivo) =>
    /supabase/i.test(readFileSync(arquivo, 'utf-8')),
  );

  expect(comReferencia.map((arquivo) => relative(raiz, arquivo).replaceAll('\\', '/'))).toEqual([]);
});
