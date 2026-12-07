# Arquitetura

## Visão geral

```mermaid
flowchart LR
    subgraph Vercel
        A[Angular 22<br/>SPA estática]
    end
    subgraph VPS["VPS Hostinger (compartilhada com o Lynx PDV)"]
        T[Traefik existente<br/>TLS, só PathPrefix /api]
        subgraph Compose["Docker Compose /opt/porganization"]
            API[API Spring Boot 4<br/>porg-api]
            DB[(Postgres 17<br/>porg-postgres)]
        end
        BK[porg-backup<br/>pg_dump + restic]
    end
    R2[(Cloudflare R2)]

    A -- "/api/auth/** (login, refresh)" --> T
    A -- "/api/** com Bearer JWT" --> T
    T --> API
    API -- "JDBC, rede interna" --> DB
    BK -- "dump diário" --> DB
    BK -- "snapshot cifrado" --> R2
```

| Parte | Onde roda | Responsabilidade |
|---|---|---|
| Frontend | Vercel (arquivos estáticos) | telas, sessão no `localStorage`, chamadas à API com o token |
| Proxy | Traefik que já existe na VPS (o mesmo do Lynx PDV) | TLS de `porg-api.lynxpdv.cloud` e roteamento só de `/api/**`; `/internal/**` e `/actuator/**` não saem da VPS |
| API | container `porg-api` (Docker Compose na VPS, 768 MB) | login próprio, regras de negócio, validação do token, jobs agendados, acesso ao banco |
| Banco | container `porg-postgres` (Postgres 17, 512 MB, sem porta publicada) | dados de todos os usuários, esquema criado pelo Flyway |
| Backup | timer `porg-backup` do systemd na VPS | `pg_dump` diário enviado com `restic` para o Cloudflare R2 (veja `docs/deploy-vps.md`) |

## Login e uma requisição autenticada

```mermaid
sequenceDiagram
    participant U as Angular
    participant API as API (Spring)
    participant DB as Postgres

    U->>API: POST /api/auth/login {email, senha}
    API->>DB: busca app_users, confere o hash bcrypt
    API->>DB: grava o hash do refresh token (família nova)
    API-->>U: accessToken (JWT ES256, 15 min) + refreshToken (30 dias)
    Note over U: sessão salva no localStorage['porg-session']
    U->>API: GET /api/me<br/>Authorization: Bearer <JWT>
    API->>API: valida assinatura (chave pública local), alg, exp, iss e aud
    API-->>U: 200 {userId, email, timezone}
    U->>API: POST /api/auth/refresh {refreshToken}
    API->>DB: revoga o token usado e emite o próximo da mesma família
    API-->>U: novo par de tokens
```

- **Frontend:**
  - O `AuthService` guarda a sessão no `localStorage` e renova o access token com o refresh token antes de vencer (uma aba por vez).
  - O `authInterceptor` só manda o token para a `apiUrl`.
  - Um 401 da API encerra a sessão.
- **Backend:**
  - O `JwtService` assina o access token com a chave privada EC P-256 do `AUTH_JWT_PRIVATE_KEY`; o `JwtDecoder` valida com a chave pública derivada dela, sem chamada externa.
  - Reusar um refresh token já trocado revoga a família inteira (sinal de token roubado).
  - O `@CurrentUser UUID userId` injeta o `sub` nos controllers.

## Decisões

| Decisão | Por quê |
|---|---|
| **Login na própria API** (bcrypt, JWT ES256 de 15 min, refresh opaco de 30 dias com rotação) | nenhum serviço externo de autenticação; o refresh fica no `localStorage` porque frontend e API estão em sites diferentes e o cookie de terceiro seria bloqueado |
| **API e banco em Docker Compose na VPS**, atrás do Traefik existente | sem custo extra e sem mexer no Lynx PDV: compose próprio, sem `ports:` publicadas, com limites de memória |
| **Jobs com `@Scheduled` dentro da API** (`InternalJobsScheduler`, ligado por `INTERNAL_DISPATCH=true`) | na VPS a API não hiberna; nenhum endpoint de cron fica exposto |
| **Deploy pelo GitHub Actions** (`backend.yml`): imagem no GHCR e `deploy.sh` na VPS com rollback | a tag anterior fica em `.current_tag`; se a API nova não ficar saudável, volta sozinha |
| **Backup diário com `restic`** para o R2, além do snapshot semanal da Hostinger | restaurar o snapshot volta a VPS inteira, inclusive o Lynx |
| **RLS ativo sem policies** em toda tabela (`RowLevelSecurityTest`) | herança do banco anterior; não atrapalha a API, que conecta como dona das tabelas, e sair dele exige mexer em todas |
| **Multiusuário por `user_id`** em toda tabela; registro de outro usuário responde **404** | cada consulta filtra pelo usuário do token; 404, e não 403, para não revelar que o id existe |
| **Flyway** com `ddl-auto=validate` | o esquema é versionado; o Hibernate só confere e falha na subida se entidade e tabela divergirem |
| Erros como **`ProblemDetail`** (RFC 9457), em português | um formato só para o frontend; 500 nunca expõe mensagem interna |
| Dinheiro em `BigDecimal` / `NUMERIC(14,2)`, trafegando como string | sem erro de ponto flutuante em centavos |
| Angular **zoneless** com signals | padrão do Angular 22; o estado (ex.: sessão) é signal e as telas reagem sozinhas |

## Backend

Pacotes em `com.porganization`:

| Pacote | Conteúdo |
|---|---|
| `auth` | cadastro, confirmação de e-mail, login, refresh, logout, troca de senha, `JwtService` |
| `security` | `SecurityConfig` (resource server, CORS), `@CurrentUser`, `GET /api/me` |
| `common` | `GlobalExceptionHandler`, `NotFoundException`, health check |
| `config` | configurações transversais (locale pt-BR) |
| `settings` | preferências do usuário (`user_settings`) |
| `commitments`, `studies`, `finance`, `tasks`, `notifications`, `integrations`, `today` | um por área do produto |

Os testes de integração herdam de `support.IntegrationTest`, que tem contexto completo, MockMvc, Postgres do Testcontainers e o `TestJwks`, que assina tokens reais com a chave de teste configurada na API.

## Frontend

| Pasta | Conteúdo |
|---|---|
| `core/` | `AuthService`, guard, interceptor, locale pt-BR, push, tema |
| `layout/` | `ShellComponent` (barra + menu lateral responsivo) |
| `shared/` | componentes reutilizáveis |
| `features/` | uma pasta por área (`auth`, `today`, `commitments`, `studies`, `finance`, `settings`), sempre com `loadComponent` |

Os e2e (`frontend/e2e`) simulam a sessão no `localStorage`, então rodam sem credenciais.

## Segurança do repositório

O repositório é público. O `.gitignore`, o hook pre-commit (`check-secrets` + gitleaks), o CI `segredos`, o push protection do GitHub e o ruleset da `main` impedem que segredos entrem. Veja [`SECURITY.md`](../SECURITY.md).

## Histórico

Até a etapa 9 (dez/2026), a API rodava no Render (plano gratuito, que hiberna) e o banco e o login ficavam no Supabase (Postgres e Supabase Auth, com o JWT validado pelo JWKS). Como a API hibernava, os lembretes eram disparados por um cron externo chamando um endpoint protegido. A virada para a VPS está em [`virada-vps.md`](virada-vps.md).
