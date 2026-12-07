# POrganization

[![backend](https://github.com/pedrinzz10/POrganization/actions/workflows/backend.yml/badge.svg)](https://github.com/pedrinzz10/POrganization/actions/workflows/backend.yml)
[![frontend](https://github.com/pedrinzz10/POrganization/actions/workflows/frontend.yml/badge.svg)](https://github.com/pedrinzz10/POrganization/actions/workflows/frontend.yml)
[![segredos](https://github.com/pedrinzz10/POrganization/actions/workflows/secrets.yml/badge.svg)](https://github.com/pedrinzz10/POrganization/actions/workflows/secrets.yml)

Organizador pessoal que reúne **compromissos**, **estudos** e **finanças** em um só app, com uma tela **Hoje** que mostra o que fazer, o que revisar e o que pagar no dia.

## Funcionalidades

| Área | O que faz | Etapa |
|---|---|---|
| Base | Login próprio (e-mail e senha), layout responsivo, CI e deploy | 1 ✅ |
| Compromissos | Criação rápida (título, dia e hora), recorrência, visões de dia, semana, mês e ano | 2 |
| Estudos | Matérias com tags e prioridade, timer, revisões em mini aulas agendadas por repetição espaçada (FSRS) | 3 |
| Finanças | Contas, transações, cartão com fatura e parcelas, fixos, orçamentos com alerta, metas e dashboard | 4 |
| Integrações | Lembretes por e-mail e push, resumo diário e Google Calendar nos dois sentidos | 5 |

## Arquitetura

```mermaid
flowchart LR
    U[Navegador] -->|Angular| V[Vercel]
    U -->|"/api/auth/** (login, refresh)"| T[Traefik na VPS]
    U -->|"/api/** + Bearer JWT"| T
    T -->|só PathPrefix /api| R[API Spring Boot<br/>Docker Compose]
    R -->|JDBC, rede interna| DB[(Postgres 17<br/>Docker Compose)]
    DB -.->|pg_dump + restic, diário| B[(Cloudflare R2)]
```

O frontend fica na Vercel. A API Spring e o Postgres rodam em Docker Compose na VPS da Hostinger, atrás do Traefik que já existe lá (compartilhado com o Lynx PDV), em `https://porg-api.lynxpdv.cloud`. O login é da própria API: senha com bcrypt, access token JWT ES256 de 15 minutos assinado pela API e refresh token de 30 dias com rotação. Os jobs (lembretes, resumos, Google) rodam com `@Scheduled` dentro da API, e o banco tem backup diário com `restic`. Detalhes, decisões e o fluxo de uma requisição estão em [`docs/arquitetura.md`](docs/arquitetura.md).

| Camada | Tecnologia |
|---|---|
| Backend | Java 21, Spring Boot 4 (Web MVC, Security OAuth2 Resource Server, Data JPA, Flyway, Actuator) |
| Frontend | Angular 22 (standalone, zoneless, signals), Angular Material |
| Banco e auth | Postgres 17 em container; login próprio da API (bcrypt, JWT ES256, refresh rotativo) |
| Deploy | VPS Hostinger (API + Postgres em Docker Compose, Traefik), Vercel (frontend) |
| Testes | JUnit 5, Testcontainers, MockMvc, Vitest, Playwright |

## Estrutura

```
backend/     API Spring Boot (com.porganization.*)
frontend/    app Angular (src/app/{core,shared,layout,features})
deploy/      compose, deploy.sh e backup da VPS
docs/        arquitetura, decisões, deploy na VPS e roteiro da virada
scripts/     verificações do repositório (estrutura, segredos, CI, deploy)
.githooks/   hook pre-commit contra segredos
specs.json   as specs do plano, geradas a partir do PLANO_IMPLEMENTACAO.md
```

## Rodando localmente

**Pré-requisitos:** JDK 21 ou mais novo (o projeto compila para Java 21), Node ≥ 24.15, Docker em execução e Git. No Windows, rode os comandos no Git Bash.

```bash
# 1. Clonar e preparar (ativa o hook de segredos e cria o .env a partir do .env.example)
git clone https://github.com/pedrinzz10/POrganization.git
cd POrganization
bash scripts/setup-dev.sh

# 2. API em http://localhost:8080, com um Postgres descartável no Docker
cd backend
./mvnw spring-boot:test-run

# 3. Em outro terminal, a partir da raiz do repositório: frontend em http://localhost:4200
cd frontend
npm ci
npm start
```

Confira com `curl http://localhost:8080/api/health` → `{"status":"UP"}` e abra http://localhost:4200.

Para usar um Postgres seu (os dados ficam entre execuções), preencha o `.env` da raiz (veja [Variáveis de ambiente](#variáveis-de-ambiente)) e rode com o perfil `dev`. Nele a conta já nasce confirmada, sem precisar de SMTP:

```bash
cd backend && ./mvnw spring-boot:run -Dspring-boot.run.profiles=dev
```

## Testes

| Comando | O que roda |
|---|---|
| `cd backend && ./mvnw verify` | unitários e de integração (Postgres real via Testcontainers; precisa do Docker) |
| `cd frontend && npm test -- --watch=false` | unitários e de componente (Vitest) |
| `cd frontend && npm run e2e` | e2e com Playwright; sobe o `ng serve` sozinho e simula a sessão |
| `bash scripts/smoke-docker.sh` | a imagem Docker da API sobe com o perfil `prod` |
| `bash scripts/check-secrets.sh` | nenhum segredo nos arquivos rastreados |
| `bash scripts/check-env-docs.sh` | toda variável usada no código está documentada aqui e no `.env.example` |
| `bash scripts/test-deploy-compose.sh` | compose da VPS, `deploy.sh` com rollback e job de deploy |
| `bash scripts/test-primeira-subida.sh` | ensaio da primeira subida do stack da VPS na sua máquina |
| `bash scripts/smoke-prod.sh` | smoke contra a produção: `/api/health` com TLS válido, `/internal` e `/actuator` fechados por fora, Lynx no ar |

O CI roda os workflows `backend`, `frontend` e `segredos` em todo PR, e os três são obrigatórios para o merge na `main`.

## Variáveis de ambiente

O backend lê variáveis de ambiente. Localmente, o perfil `dev` as carrega do `.env` na raiz, que não vai para o git; o modelo está no [`.env.example`](.env.example). Em produção elas ficam em `/opt/porganization/.env` na VPS, a partir do [`deploy/.env.example`](deploy/.env.example).

| Variável | Segredo? | Descrição |
|---|---|---|
| `DB_URL` | não | JDBC do Postgres. Local: `jdbc:postgresql://localhost:5432/porganization`; na VPS o compose monta `jdbc:postgresql://porg-postgres:5432/${DB_NAME}` |
| `DB_USER` | não | usuário do banco (na VPS, `porganization`) |
| `DB_PASSWORD` | **sim** | senha do banco (na VPS, a mesma do container `porg-postgres`) |
| `AUTH_JWT_PRIVATE_KEY` | **sim** | Chave privada EC P-256 em JWK JSON (uma linha), que assina os tokens de login; gere como no `.env.example` |
| `AUTH_ISSUER` | não | Endereço público da API, claim `iss` dos tokens (local: `http://localhost:8080`; VPS: `https://porg-api.lynxpdv.cloud`) |
| `FRONTEND_ORIGIN` | não | origem liberada no CORS; padrão `http://localhost:4200`, várias separadas por vírgula; na VPS, a URL do app na Vercel |
| `INTERNAL_DISPATCH` | não | liga os jobs agendados dentro da API (lembretes, resumos, Google); padrão `false`, `true` só na VPS (fixo no compose) |
| `APP_URL` | não | endereço do app, usado nos links dos e-mails e notificações; padrão `http://localhost:4200` |
| `MAIL_HOST` | não | servidor SMTP dos lembretes por e-mail (ex.: `smtp.gmail.com`, `smtp-relay.brevo.com`); vazio = e-mail desligado |
| `MAIL_PORT` | não | porta SMTP com STARTTLS; padrão `587` |
| `MAIL_USERNAME` | não | usuário do SMTP |
| `MAIL_PASSWORD` | **sim** | senha do SMTP (no Gmail, uma *senha de app*) |
| `MAIL_FROM` | não | remetente, ex.: `POrganization <avisos@seu-dominio.com>` |
| `VAPID_PUBLIC_KEY` | não | chave pública do Web Push (vai para o navegador); gere o par com `npx web-push generate-vapid-keys` |
| `VAPID_PRIVATE_KEY` | **sim** | chave privada do Web Push; sem as duas, o push fica desligado |
| `VAPID_SUBJECT` | não | contato para os push services, ex.: `mailto:voce@exemplo.com` |
| `GOOGLE_CLIENT_ID` | não | OAuth client do Google Cloud (tipo *Aplicativo da Web*, com a Calendar API ativada) |
| `GOOGLE_CLIENT_SECRET` | **sim** | segredo desse OAuth client |
| `GOOGLE_REDIRECT_URI` | não | callback cadastrado no Google Cloud Console; na VPS: `https://porg-api.lynxpdv.cloud/api/integrations/google/callback` |
| `GOOGLE_TOKEN_KEY` | **sim** | chave AES-256 que cifra os tokens do Google no banco (`openssl rand -base64 32`); trocá-la desconecta todo mundo |
| `PORT` | não | porta HTTP da API; padrão `8080` (o compose da VPS não muda, o Traefik fala com a 8080 na rede interna) |
| `SPRING_PROFILES_ACTIVE` | não | `dev` (local, com o seu Postgres) ou `prod` (VPS, fixo no compose); sem perfil, só os testes funcionam |

Só no `.env` da VPS (lidas pelo `deploy/docker-compose.yml`, não pela API):

| Variável | Segredo? | Descrição |
|---|---|---|
| `GITHUB_OWNER` | não | dono do repositório no GitHub (imagem `ghcr.io/<dono>/porganization-api`) |
| `IMAGE_TAG` | não | tag da imagem da API; o `deploy.sh` atualiza |
| `TRAEFIK_NETWORK` | não | rede Docker do Traefik existente (veja `docs/deploy-vps.md`) |
| `TRAEFIK_CERTRESOLVER` | não | certresolver do Traefik existente |
| `DB_NAME` | não | nome do banco criado no `porg-postgres` (padrão `porganization`) |

O frontend não tem segredos. Os valores ficam em `frontend/src/environments/`:

| Campo | Descrição |
|---|---|
| `apiUrl` | URL da API com `/api` no fim (`http://localhost:8080/api` local, `https://porg-api.lynxpdv.cloud/api` em produção) |

As regras sobre segredos e o que fazer se algum vazar estão em [`SECURITY.md`](SECURITY.md).

## Deploy

| Parte | Onde | Como publica |
|---|---|---|
| Frontend | Vercel (Root Directory = `frontend`; o [`vercel.json`](frontend/vercel.json) define o build e o rewrite de SPA) | a cada merge na `main` |
| API + Postgres | VPS Hostinger, `/opt/porganization`, Docker Compose atrás do Traefik | job `deploy` do `backend.yml`: publica a imagem no GHCR e roda o `deploy.sh` na VPS por SSH (com rollback automático se a API não ficar saudável) |
| Backup | `restic` diário para o Cloudflare R2 (`deploy/backup`) | timer `porg-backup` do systemd na VPS |

- Preparar a VPS (usuário, firewall, fail2ban, swap, Traefik, backup, segredos e primeira subida): [`docs/deploy-vps.md`](docs/deploy-vps.md).
- Roteiro da virada para a VPS, com as conferências e como voltar atrás: [`docs/virada-vps.md`](docs/virada-vps.md).
- Smoke test contra a produção:
  ```bash
  bash scripts/smoke-prod.sh
  cd frontend
  PROD_BASE_URL=https://<app>.vercel.app PROD_API_URL=https://porg-api.lynxpdv.cloud/api \
  E2E_USER_EMAIL=<usuario-de-teste> E2E_USER_PASSWORD=<senha> npm run e2e:prod
  ```

## Como o projeto é desenvolvido

O trabalho é dividido em 58 specs no [`PLANO_IMPLEMENTACAO.md`](PLANO_IMPLEMENTACAO.md), consolidadas no [`specs.json`](specs.json). Cada spec tem critérios de aceite e os testes que os provam:

1. Status `em_andamento` e uma branch `spec/<ID>-<assunto>`.
2. Testes dos critérios escritos primeiro e vistos falhando.
3. Implementação até passarem, e `./mvnw verify` / `npm test`.
4. Status `em_revisao` e PR para a `main`. O CI precisa ficar verde.
5. Depois do merge, status `concluida`.

Depois de editar uma spec no plano, rode `python scripts/build_specs.py`. O esquema completo está em [`specs/README.md`](specs/README.md).
