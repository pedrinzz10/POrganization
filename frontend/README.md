# POrganization: frontend

App Angular 22 (standalone, zoneless, signals) com Angular Material.

| Comando | O que faz |
|---|---|
| `npm start` | servidor de desenvolvimento em http://localhost:4200 |
| `npm test -- --watch=false` | testes unitários e de componente (Vitest) |
| `npm run build` | build de produção em `dist/` |

A URL da API fica em `src/environments/`; só valores públicos entram ali. O login é feito pela própria API (`/api/auth/login`, `/signup`, `/refresh` e `/logout`): o `AuthService` guarda a sessão em `localStorage['porg-session']` e renova o token quando faltam menos de 60 s para expirar.

Novos arquivos seguem a convenção com sufixo (`*.component.ts`, `*.service.ts`), já configurada no `angular.json`: `npx ng generate component features/x` gera `x.component.ts` com a classe `XComponent`.
