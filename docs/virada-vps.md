# Virada para a VPS

Roteiro para colocar a produção no ar na VPS da Hostinger: API Spring e Postgres em Docker Compose
atrás do Traefik, em `https://porg-api.lynxpdv.cloud`, e o frontend na Vercel apontando para lá.

O banco começa vazio (não há dados para migrar) e a conta é criada de novo pelo app. Os horários
são relativos ao merge da `etapa-9-vps` na `main` (**T0**). Cada passo tem um comando de
conferência: só siga para o próximo com a conferência certa.

| Marca | O quê |
|---|---|
| T-1d | ensaio local, pré-requisitos da VPS e do GitHub, Google Cloud Console |
| T-30 | dry-run do frontend num Preview da Vercel |
| T-5 | desligar o cron externo e suspender o Render |
| T0 | merge na `main`: deploy da API na VPS e do frontend na Vercel |
| T+5 | criar e confirmar a conta pelo app |
| T+30 | smoke test e conferência dos jobs e do backup |

## T-1d: ensaio e pré-requisitos

1. **Ensaio na sua máquina** (sobe o mesmo compose com Mailpit, cria e confirma uma conta e derruba
   tudo no fim):

   ```bash
   bash scripts/test-primeira-subida.sh
   ```

   Conferência: sai 0.

2. **VPS pronta** pelas seções 1 a 6 e 8 do [`deploy-vps.md`](deploy-vps.md): usuário `deploy`,
   firewall, fail2ban, swap, Traefik (somente leitura), backup e, da seção 8, os arquivos em
   `/opt/porganization` e o `.env`. A subida do stack, a criação da conta e a confirmação da seção 8
   acontecem neste roteiro, em T0 e T+5. No `.env`, o SMTP precisa estar completo (`MAIL_HOST`,
   `MAIL_PORT`, `MAIL_USERNAME`, `MAIL_PASSWORD` e `MAIL_FROM`), o `FRONTEND_ORIGIN` e o `APP_URL`
   são a URL de produção do app na Vercel e o `GOOGLE_REDIRECT_URI` é
   `https://porg-api.lynxpdv.cloud/api/integrations/google/callback`.

   Do backup (seção 6), instale as unidades e ative o `porg-backup.timer` agora, mas **não** rode o
   `porg-backup.service` ainda: o `porg-postgres` só sobe em T0, e a primeira execução fica para T+30.

   Conferência, na VPS (mostra só os nomes, nunca os valores):

   ```bash
   cd /opt/porganization
   ls docker-compose.yml deploy.sh confirmar-conta.sh .env
   stat -c '%a %U' .env                       # 600 deploy
   grep -E '^(MAIL_HOST|MAIL_PORT|MAIL_USERNAME|MAIL_PASSWORD|MAIL_FROM|AUTH_JWT_PRIVATE_KEY|DB_PASSWORD|TRAEFIK_NETWORK|TRAEFIK_CERTRESOLVER|FRONTEND_ORIGIN|APP_URL|GOOGLE_REDIRECT_URI)=.+' .env | cut -d= -f1
   systemctl list-timers porg-backup.timer
   ```

   A lista do `grep` precisa ter os 12 nomes. Da sua máquina, o DNS já aponta para a VPS:

   ```bash
   dig +short porg-api.lynxpdv.cloud          # IP da VPS
   ```

3. **GitHub:** secrets `VPS_HOST`, `VPS_USER` e `VPS_SSH_KEY` e a variável
   `VPS_DEPLOY_ENABLED=true` no repositório (sem a variável, o job `deploy` do `backend.yml` não roda).

   ```bash
   gh secret list                             # VPS_HOST, VPS_USER, VPS_SSH_KEY
   gh variable list                           # VPS_DEPLOY_ENABLED  true
   ```

4. **Google Cloud Console:** no OAuth client do Calendar, em *URIs de redirecionamento
   autorizados*, cadastre `https://porg-api.lynxpdv.cloud/api/integrations/google/callback`.

   Conferência: a URL aparece na lista do client, igual ao `GOOGLE_REDIRECT_URI` do `.env`.

5. **PR da `etapa-9-vps` para a `main`** aberto, com o CI verde.

   ```bash
   gh pr checks <numero-do-pr>                # backend, frontend e segredos verdes
   ```

## T-30: dry-run num Preview da Vercel

A Vercel gera um Preview para o PR da `etapa-9-vps`, já com o `environment.ts` apontando para
`https://porg-api.lynxpdv.cloud/api`. A API ainda não está no ar (até T0 o Traefik serve um
certificado não confiável para `porg-api`), e depois dela o CORS só vai aceitar a origem do
`FRONTEND_ORIGIN` (a URL de produção do app). Por isso o dry-run não testa login nem chamada à API;
não acrescente a URL do Preview ao `FRONTEND_ORIGIN`.

O dry-run confere só:

- o build do Preview terminou sem erro (painel da Vercel ou o check `Vercel` do PR);
- o rewrite de SPA funciona numa rota interna;
- o bundle tem a URL nova da API, `porg-api.lynxpdv.cloud`.

```bash
PREVIEW=https://<url-do-preview>.vercel.app
curl -s -o /dev/null -w '%{http_code}\n' "$PREVIEW/hoje"        # 200 (rewrite de SPA)
MAIN_JS="$(curl -s "$PREVIEW/" | grep -oE 'main-[A-Za-z0-9]+\.js' | head -n 1)"
curl -s "$PREVIEW/$MAIN_JS" | grep -o 'porg-api.lynxpdv.cloud' | head -n 1
```

## T-5: desligar o cron externo e suspender o Render

1. No cron-job.org, **desative** o job que chamava os lembretes na API antiga. Na VPS os jobs rodam
   com `@Scheduled` dentro da própria API, e não existe mais endpoint de cron.

   Conferência: o job aparece como inativo e o histórico não ganha execuções novas.

2. No painel do Render, abra o serviço `porganization-api` e use **Suspend Service**.

   Conferência: o serviço aparece como *Suspended* e o `/api/health` da URL antiga não responde
   mais 200.

## T0: merge e deploy

1. **Merge** do PR da `etapa-9-vps` na `main`:

   ```bash
   gh pr merge <numero-do-pr> --merge
   ```

2. **API:** o job `deploy` do `backend.yml` publica a imagem `sha-<commit>` no GHCR, copia o
   `docker-compose.yml` e o `deploy.sh` para `/opt/porganization` e roda o `deploy.sh` na VPS. O
   Postgres sobe junto, vazio, e o Flyway cria as tabelas na primeira subida da API.

   ```bash
   gh run list --workflow backend.yml --branch main -L 1   # concluído com sucesso
   gh run view <id-do-run>                                 # job deploy verde
   ```

   Na VPS:

   ```bash
   cd /opt/porganization
   cat .current_tag                                        # sha-<7 primeiros do commit do merge>
   docker compose ps                                       # porg-api e porg-postgres healthy
   curl -s https://porg-api.lynxpdv.cloud/api/health       # {"status":"UP"}
   ```

3. **Frontend:** a Vercel publica a `main` em produção sozinha.

   Conferência: no painel da Vercel o deployment de produção da `main` está *Ready* e
   `curl -s -o /dev/null -w '%{http_code}\n' https://<app>.vercel.app/` responde 200.

## T+5: criar e confirmar a conta

1. Abra o app de produção, vá em **Criar conta** e cadastre o seu e-mail com uma senha nova.
2. Confirme pelo link do e-mail. Se ele não chegar, procure o erro e confirme direto no banco:

   ```bash
   cd /opt/porganization
   docker compose logs porg-api | grep "Falha ao enviar"
   bash /opt/porganization/confirmar-conta.sh <seu-email>   # sai 0 se confirmou
   ```

3. Entre no app.

   Conferência: a tela **Hoje** abre depois do login e, ao recarregar a página, a sessão continua.

4. Como o banco é novo, refaça o que dependia do banco antigo: em **Configurações**, reconecte o
   Google Calendar (se usar) e ative de novo o push neste navegador.

## T+30: smoke test e conferências

1. **Smoke da produção** (health com TLS válido, `/internal` e `/actuator` fechados por fora e o
   Lynx no ar):

   ```bash
   bash scripts/smoke-prod.sh                 # sai 0
   ```

2. **Jobs:** crie um compromisso para daqui a 15 minutos com lembrete de 10 minutos.

   Conferência: o lembrete chega (e-mail ou push) e o log não tem falha de job (o `grep` não
   mostra nada):

   ```bash
   cd /opt/porganization
   docker compose logs --since 30m porg-api | grep "Falha no job agendado"
   ```

3. **Backup:** rode a primeira execução na hora, sem esperar o timer, numa sessão de **root** (o
   usuário `deploy` não tem senha para o `sudo`):

   ```bash
   # como root na VPS
   systemctl start porg-backup.service
   journalctl -u porg-backup.service -n 20 --no-pager   # termina sem erro, com o snapshot enviado
   ```

4. **Lynx PDV** continua no ar (o `smoke-prod.sh` já confere `https://api.lynxpdv.cloud`).

Depois disso, mude o status da V12 para `concluida` no `PLANO_IMPLEMENTACAO.md` e regenere o
`specs.json`:

```bash
python scripts/build_specs.py
```

## Voltar atrás

Não há mais Render nem Supabase para onde voltar: o projeto do Supabase foi excluído. Voltar atrás
significa voltar para a versão anterior **na VPS** e **na Vercel**.

- **API (VPS):** rode o `deploy.sh` com a tag anterior. A tag em uso fica em `.current_tag`; a
  anterior está no histórico do Actions (a tag `sha-<commit>` do deploy de antes, no log do job
  `deploy`).

  Antes, entre no `ghcr.io` com o seu usuário do GitHub e um token com o escopo `read:packages` (o
  comando pede o token; não o grave em arquivo). O login que o deploy automático deixa na VPS usa o
  token do próprio job do Actions, que expira quando o job termina, então o `pull` da tag anterior
  falharia sem um login novo.

  ```bash
  cd /opt/porganization
  docker login ghcr.io -u <seu-usuario-do-github>
  cat .current_tag                           # tag em uso agora
  bash ./deploy.sh <tag anterior>            # ex.: sha-1a2b3c4
  cat .current_tag                           # agora mostra a tag anterior
  curl -s https://porg-api.lynxpdv.cloud/api/health   # {"status":"UP"}
  ```

  O `deploy.sh` já volta sozinho para a tag de `.current_tag` se a versão nova não ficar saudável;
  o comando acima é para quando ela sobe, mas está com defeito. Uma migração do Flyway já aplicada
  não é desfeita: se a versão ruim trouxe migração, corrija para a frente com uma versão nova.

- **Frontend (Vercel):** em *Deployments*, abra o deployment de produção anterior e use
  **Promote to Production** (ou *Instant Rollback*).

  Conferência: o deployment promovido aparece como *Current* em produção.

- **Primeira virada:** no primeiro deploy não existe versão anterior na VPS, e o deployment anterior
  da Vercel aponta para a API antiga, que está suspensa. Se a virada der errado, corrija para a frente
  (novo PR na `main`, que dispara o deploy de novo) ou suba uma tag que funcionou com
  `bash ./deploy.sh <tag>`.
