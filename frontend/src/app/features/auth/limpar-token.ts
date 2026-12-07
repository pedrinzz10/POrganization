import { Router } from '@angular/router';

/**
 * Tira o ?token= da barra de endereço (e do histórico) logo depois de lido: assim o link
 * do e-mail não fica salvo no navegador nem vaza em compartilhamento de tela.
 */
export function limparTokenDaUrl(router: Router): void {
  const url = router.parseUrl(router.url);
  if (!('token' in url.queryParams)) {
    return;
  }
  const { token: _removido, ...resto } = url.queryParams;
  url.queryParams = resto;
  void router.navigateByUrl(url, { replaceUrl: true });
}
