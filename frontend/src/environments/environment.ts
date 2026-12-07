// Produção (build da Vercel). Só valores públicos; nada aqui é segredo.
export const environment = {
  production: true,
  // API na VPS (Docker Compose atrás do Traefik)
  apiUrl: 'https://porg-api.lynxpdv.cloud/api',
};
