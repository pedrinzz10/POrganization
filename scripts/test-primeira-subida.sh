#!/usr/bin/env bash
# Spec V11: testes da primeira subida com banco vazio (T1), caminho da primeira conta (T2)
# e script deploy/confirmar-conta.sh (T3).
#
# Contrato assumido de deploy/docker-compose.test.yml (override de deploy/docker-compose.yml):
#   - Remove a dependência da rede externa do Traefik (ex.: networks.traefik.external: false)
#     e remove/sobrescreve container_name fixo (ex.: container_name: !reset null) para que
#     `docker compose -p <projeto único>` isole containers sem colidir com nomes da VPS.
#   - Expõe porg-api SOMENTE em 127.0.0.1 na porta ${PORG_TEST_API_PORT} (mapeada para 8080).
#   - Mantém porg-postgres sem ports publicadas.
#   - Define um serviço `mailpit` na rede interna com SMTP (porta 1025) e API HTTP (porta 8025)
#     exposta SOMENTE em 127.0.0.1 na porta ${PORG_TEST_MAIL_PORT}.
#   - Aponta o SMTP de porg-api para `mailpit` (MAIL_HOST=mailpit, MAIL_PORT=1025, compatível
#     com SMTP sem auth/STARTTLS do Mailpit), mantém porganization.auth.require-email-confirmation
#     ligado (true) e respeita APP_URL do .env de teste.
#   - Usa a imagem local construída por este script (ghcr.io/${GITHUB_OWNER}/porganization-api:${IMAGE_TAG},
#     com GITHUB_OWNER=teste e IMAGE_TAG=primeira-subida).
#
# Contrato assumido de deploy/confirmar-conta.sh <email>:
#   - Executa `docker exec` no container Postgres indicado por PORG_POSTGRES_CONTAINER
#     (padrão em produção: porg-postgres), usando o usuário/banco do container
#     ($POSTGRES_USER/$POSTGRES_DB ou DB_USER/DB_NAME com padrão porganization).
#   - Busca a conta em app_users sem diferenciar maiúsculas/minúsculas; se email_confirmed_at
#     for NULL, confirma e sai 0; se já estiver confirmada, não altera email_confirmed_at e sai 0.
#   - Sai diferente de 0 quando o e-mail não existe (ou argumento ausente).
#   - Nunca imprime hash bcrypt ($2a$/$2b$/$2y$) nem tokens na saída.
#
# Uso: bash scripts/test-primeira-subida.sh
set -euo pipefail

ROOT="$(git rev-parse --show-toplevel)"
COMPOSE_BASE="$ROOT/deploy/docker-compose.yml"
COMPOSE_TEST="$ROOT/deploy/docker-compose.test.yml"
CONFIRM_SCRIPT="$ROOT/deploy/confirmar-conta.sh"
MIGRATIONS_DIR="$ROOT/backend/src/main/resources/db/migration"

PROJECT="porg-v11-$$"
GITHUB_OWNER="teste"
IMAGE_TAG="primeira-subida"
IMAGE="ghcr.io/${GITHUB_OWNER}/porganization-api:${IMAGE_TAG}"
API_PORT="${PORG_TEST_API_PORT:-18081}"
MAIL_PORT="${PORG_TEST_MAIL_PORT:-18025}"
API_URL="http://127.0.0.1:${API_PORT}"
MAIL_URL="http://127.0.0.1:${MAIL_PORT}"
APP_URL_TEST="http://127.0.0.1:4200"
DB_NAME="porganization"
DB_USER="porganization"

TMP="$(mktemp -d)"
ENV_FILE="$TMP/.env"
HTTP_BODY="$TMP/http.body"
HTTP_ERR="$TMP/http.err"
HTTP_STATUS=""
PG_CONTAINER=""
stack_started=false
failures=0

ok() { echo "ok: $1"; }
fail() { echo "FALHA: $1"; failures=$((failures + 1)); }

compose() {
  docker compose -p "$PROJECT" \
    --env-file "$ENV_FILE" \
    -f "$COMPOSE_BASE" \
    -f "$COMPOSE_TEST" \
    "$@"
}

cleanup() {
  if [ "$stack_started" = true ] && [ -f "$COMPOSE_TEST" ] && [ -f "$ENV_FILE" ]; then
    compose down -v --remove-orphans >/dev/null 2>&1 || true
  fi
  rm -rf "$TMP"
}
trap cleanup EXIT

for cmd in docker curl jq node base64; do
  if ! command -v "$cmd" >/dev/null 2>&1; then
    echo "ERRO DE SETUP: ferramenta obrigatória ausente no PATH: $cmd" >&2
    exit 1
  fi
done

http_req() {
  local method="$1" url="$2" auth="${3:-}" body="${4:-}"
  local args=(-sS -X "$method" -o "$HTTP_BODY" -w '%{http_code}')
  if [ -n "$auth" ]; then
    args+=(-H "Authorization: Bearer $auth")
  fi
  if [ -n "$body" ]; then
    args+=(-H "Content-Type: application/json" --data "$body")
  fi
  : > "$HTTP_BODY"
  : > "$HTTP_ERR"
  HTTP_STATUS="$(curl "${args[@]}" "$url" 2>"$HTTP_ERR" || echo "000")"
  HTTP_STATUS="$(printf '%s' "$HTTP_STATUS" | tr -d '\r\n')"
}

pg_query() {
  docker exec "$PG_CONTAINER" \
    psql -v ON_ERROR_STOP=1 -U "$DB_USER" -d "$DB_NAME" -tA -c "$1" | tr -d '\r'
}

jwt_sub() {
  local payload="${1#*.}"
  payload="${payload%%.*}"
  payload="$(printf '%s' "$payload" | tr '_-' '/+')"
  while [ $(( ${#payload} % 4 )) -ne 0 ]; do payload="${payload}="; done
  printf '%s' "$payload" | base64 -d 2>/dev/null | jq -r '.sub // ""' | tr -d '\r\n'
}

# Aguarda um e-mail no Mailpit para $1 e grava o corpo completo em $2.
wait_mailpit_body() {
  local target_email="$1" out_file="$2" msg_id=""
  local target_lc
  target_lc="$(printf '%s' "$target_email" | tr '[:upper:]' '[:lower:]')"
  for _ in $(seq 1 15); do
    if curl -fsS "${MAIL_URL}/api/v1/messages" > "$TMP/mailpit-list.json" 2>/dev/null; then
      msg_id="$(jq -r --arg to "$target_lc" '
        [.messages[]? | select((.To // []) | any((.Address // "" | ascii_downcase) == $to))]
        | .[0].ID // ""
      ' "$TMP/mailpit-list.json" | tr -d '\r\n')"
      if [ -n "$msg_id" ]; then
        if curl -fsS "${MAIL_URL}/api/v1/message/${msg_id}" > "$TMP/mailpit-msg.json" 2>/dev/null; then
          jq -r '(.HTML // "") + "\n" + (.Text // "")' "$TMP/mailpit-msg.json" > "$out_file"
          return 0
        fi
      fi
    fi
    sleep 1
  done
  return 1
}

assert_no_secret_leak() {
  local label="$1" output="$2" pwd_hash="${3:-}" token_hash="${4:-}" raw_token="${5:-}"
  local leaked=""
  if printf '%s\n' "$output" | grep -qE '\$2[aby]\$'; then
    leaked="${leaked} prefixo bcrypt (\$2a\$/\$2b\$/\$2y\$);"
  fi
  if [ -n "$pwd_hash" ] && printf '%s\n' "$output" | grep -qF "$pwd_hash"; then
    leaked="${leaked} password_hash;"
  fi
  if [ -n "$token_hash" ] && printf '%s\n' "$output" | grep -qF "$token_hash"; then
    leaked="${leaked} token_hash;"
  fi
  if [ -n "$raw_token" ] && printf '%s\n' "$output" | grep -qF "$raw_token"; then
    leaked="${leaked} token de confirmação;"
  fi
  if [ -z "$leaked" ]; then
    ok "$label: saída não contém hash bcrypt (\$2a\$) nem token"
  else
    fail "$label: saída vazou segredo ($leaked)"
  fi
}

# ==============================================================================
# Setup: .env temporário (chave EC P-256 descartável) e build da imagem de prod
# ==============================================================================
echo "== setup: gerando .env temporário com chave EC P-256 descartável"
DB_PASS="$(head -c 18 /dev/urandom | base64 | tr -dc 'A-Za-z0-9')"
AUTH_KEY="$(node -e "crypto.subtle.generateKey({name:'ECDSA',namedCurve:'P-256'},true,['sign']).then(k=>crypto.subtle.exportKey('jwk',k.privateKey)).then(j=>console.log(JSON.stringify({...j,kid:'v11-test',alg:'ES256',use:'sig'})))" | tr -d '\r\n')"

if ! printf '%s\n' "$AUTH_KEY" | jq -e '.kty == "EC" and .crv == "P-256" and (.d | length > 0)' >/dev/null 2>&1; then
  echo "ERRO DE SETUP: falha ao gerar AUTH_JWT_PRIVATE_KEY EC P-256" >&2
  exit 1
fi

cat > "$ENV_FILE" <<EOF
GITHUB_OWNER=${GITHUB_OWNER}
IMAGE_TAG=${IMAGE_TAG}
TRAEFIK_NETWORK=porg_test_traefik_$$
TRAEFIK_CERTRESOLVER=testresolver
DB_NAME=${DB_NAME}
DB_USER=${DB_USER}
DB_PASSWORD=${DB_PASS}
AUTH_JWT_PRIVATE_KEY='${AUTH_KEY}'
AUTH_ISSUER=${API_URL}
FRONTEND_ORIGIN=${APP_URL_TEST}
APP_URL=${APP_URL_TEST}
CRON_SECRET=
MAIL_HOST=mailpit
MAIL_PORT=1025
MAIL_USERNAME=
MAIL_PASSWORD=
MAIL_FROM=no-reply@teste.local
VAPID_PUBLIC_KEY=
VAPID_PRIVATE_KEY=
VAPID_SUBJECT=
GOOGLE_CLIENT_ID=
GOOGLE_CLIENT_SECRET=
GOOGLE_REDIRECT_URI=
GOOGLE_TOKEN_KEY=
PORG_TEST_API_PORT=${API_PORT}
PORG_TEST_MAIL_PORT=${MAIL_PORT}
EOF
ok "setup: .env de teste gerado em diretório temporário com chave EC P-256 descartável"

echo "== setup: docker build da imagem de produção ($IMAGE)"
docker build -q -f "$ROOT/backend/Dockerfile" -t "$IMAGE" "$ROOT/backend" >/dev/null
ok "setup: imagem de produção construída ($IMAGE)"

# ==============================================================================
# T1 (CA1): override de teste + stack healthy + Flyway completo sem BASELINE
# e sem schemas do Supabase (auth, storage).
# ==============================================================================
echo "== T1 (CA1): subida do stack da VPS com override de teste e banco vazio"
stack_ready=false

if [ ! -f "$COMPOSE_BASE" ]; then
  fail "T1 (CA1): deploy/docker-compose.yml não existe"
elif [ ! -f "$COMPOSE_TEST" ]; then
  fail "T1 (CA1): deploy/docker-compose.test.yml não existe"
  fail "T2 (CA2): impossível ensaiar a primeira conta sem deploy/docker-compose.test.yml"
  if [ ! -f "$CONFIRM_SCRIPT" ]; then
    fail "T3 (CA3): deploy/confirmar-conta.sh não existe"
  else
    fail "T3 (CA3): impossível testar deploy/confirmar-conta.sh sem deploy/docker-compose.test.yml"
  fi
else
  if compose config --format json > "$TMP/compose.json" 2> "$TMP/compose.err"; then
    ok "T1 (CA1): docker compose config validou com deploy/docker-compose.yml + deploy/docker-compose.test.yml"
  else
    fail "T1 (CA1): docker compose config falhou: $(tr '\n' ' ' < "$TMP/compose.err")"
  fi

  if [ -s "$TMP/compose.json" ]; then
    ext_nets="$(jq -r '[(.networks // {}) | to_entries[] | select(.value.external == true) | .key] | join(",")' "$TMP/compose.json" | tr -d '\r\n')"
    if [ -z "$ext_nets" ]; then
      ok "T1 (CA1): override não depende de rede externa do Traefik"
    else
      fail "T1 (CA1): override ainda declara rede(s) externa(s): $ext_nets"
    fi

    api_ports_ok="$(jq -r --arg port "$API_PORT" '
      (.services["porg-api"].ports // []) as $p |
      (($p | length) > 0)
      and ($p | all(.host_ip == "127.0.0.1"))
      and ($p | any(.target == 8080 and (.published | tostring) == $port))
    ' "$TMP/compose.json" | tr -d '\r\n')"
    if [ "$api_ports_ok" = "true" ]; then
      ok "T1 (CA1): porg-api expõe 8080 somente em 127.0.0.1:${API_PORT}"
    else
      fail "T1 (CA1): porg-api precisa expor 8080 somente em 127.0.0.1:\${PORG_TEST_API_PORT} (atual: $(jq -c '.services["porg-api"].ports // []' "$TMP/compose.json" | tr -d '\r\n'))"
    fi

    pg_ports_len="$(jq -r '(.services["porg-postgres"].ports // []) | length' "$TMP/compose.json" | tr -d '\r\n')"
    if [ "$pg_ports_len" = "0" ]; then
      ok "T1 (CA1): porg-postgres continua sem ports publicadas"
    else
      fail "T1 (CA1): porg-postgres não deve publicar ports no override (encontrado: $pg_ports_len)"
    fi

    mailpit_ok="$(jq -r --arg port "$MAIL_PORT" '
      (.services.mailpit != null) and
      ((.services.mailpit.ports // []) as $p |
        (($p | length) > 0)
        and ($p | all(.host_ip == "127.0.0.1"))
        and ($p | any(.target == 8025 and (.published | tostring) == $port)))
    ' "$TMP/compose.json" | tr -d '\r\n')"
    if [ "$mailpit_ok" = "true" ]; then
      ok "T1 (CA1): serviço mailpit definido com API HTTP 8025 somente em 127.0.0.1:${MAIL_PORT}"
    else
      fail "T1 (CA1): serviço mailpit ausente ou porta 8025 não exposta somente em 127.0.0.1:\${PORG_TEST_MAIL_PORT}"
    fi

    resolved_mail_host="$(jq -r '.services["porg-api"].environment.MAIL_HOST // ""' "$TMP/compose.json" | tr -d '\r\n')"
    resolved_app_url="$(jq -r '.services["porg-api"].environment.APP_URL // ""' "$TMP/compose.json" | tr -d '\r\n')"
    req_confirm="$(jq -r '.services["porg-api"].environment.PORGANIZATION_AUTH_REQUIRE_EMAIL_CONFIRMATION // ""' "$TMP/compose.json" | tr -d '\r\n')"
    if [ "$resolved_mail_host" = "mailpit" ] && [ "$resolved_app_url" = "$APP_URL_TEST" ] && [ "$req_confirm" != "false" ]; then
      ok "T1 (CA1): porg-api configurado com MAIL_HOST=mailpit, APP_URL=${APP_URL_TEST} e confirmação de e-mail ligada"
    else
      fail "T1 (CA1): ambiente do porg-api incorreto (MAIL_HOST='$resolved_mail_host', APP_URL='$resolved_app_url', require-confirm='${req_confirm:-default:true}')"
    fi

    echo "== T1: subindo stack (projeto $PROJECT) e aguardando porg-api healthy em até 120 s"
    stack_started=true
    if compose up -d >"$TMP/up.out" 2>&1; then
      api_cid="$(compose ps -q porg-api | tr -d '\r\n')"
      pg_cid="$(compose ps -q porg-postgres | tr -d '\r\n')"
      if [ -z "$api_cid" ] || [ -z "$pg_cid" ]; then
        fail "T1 (CA1): containers porg-api ou porg-postgres não foram criados"
      else
        PG_CONTAINER="$(docker inspect -f '{{.Name}}' "$pg_cid" | sed 's|^/||' | tr -d '\r\n')"
        api_health=""
        for _ in $(seq 1 120); do
          api_health="$(docker inspect -f '{{if .State.Health}}{{.State.Health.Status}}{{else}}{{.State.Status}}{{end}}' "$api_cid" 2>/dev/null | tr -d '\r\n' || true)"
          if [ "$api_health" = "healthy" ]; then
            break
          fi
          api_running="$(docker inspect -f '{{.State.Running}}' "$api_cid" 2>/dev/null | tr -d '\r\n' || true)"
          if [ "$api_running" != "true" ]; then
            break
          fi
          sleep 1
        done

        if [ "$api_health" = "healthy" ]; then
          ok "T1 (CA1): porg-api ficou healthy em até 120 s"
          stack_ready=true
        else
          fail "T1 (CA1): porg-api não ficou healthy em 120 s (status='$api_health')"
          echo "--- últimas linhas de log do porg-api ---"
          compose logs --tail=40 porg-api || true
        fi
      fi
    else
      fail "T1 (CA1): docker compose up -d falhou: $(tail -n 10 "$TMP/up.out" | tr '\n' ' ')"
    fi
  fi

  if [ "$stack_ready" = true ]; then
    expected_migrations="$(find "$MIGRATIONS_DIR" -maxdepth 1 -type f -name 'V*.sql' | wc -l | tr -d ' \r\n')"
    actual_migrations="$(pg_query "select count(*) from flyway_schema_history;")"
    failed_migrations="$(pg_query "select count(*) from flyway_schema_history where not success;")"
    baseline_rows="$(pg_query "select count(*) from flyway_schema_history where type = 'BASELINE';")"

    if [ "$expected_migrations" -gt 0 ] \
      && [ "$actual_migrations" = "$expected_migrations" ] \
      && [ "$failed_migrations" = "0" ]; then
      ok "T1 (CA1): flyway_schema_history tem ${actual_migrations} migrações (igual aos ${expected_migrations} arquivos V*.sql), todas com sucesso"
    else
      fail "T1 (CA1): flyway_schema_history inconsistente (esperado=$expected_migrations, encontrado=$actual_migrations, falhas=$failed_migrations)"
    fi

    if [ "$baseline_rows" = "0" ]; then
      ok "T1 (CA1): nenhuma linha com type BASELINE em flyway_schema_history"
    else
      fail "T1 (CA1): encontradas $baseline_rows linha(s) com type BASELINE em flyway_schema_history"
    fi

    has_public="$(pg_query "select count(*) from information_schema.schemata where schema_name = 'public';")"
    supabase_schemas="$(pg_query "select schema_name from information_schema.schemata where schema_name in ('auth', 'storage') order by schema_name;" | tr '\n' ',' | sed 's/,$//')"
    if [ "$has_public" = "1" ] && [ -z "$supabase_schemas" ]; then
      ok "T1 (CA1): banco não contém schemas do Supabase (auth, storage)"
    else
      fail "T1 (CA1): validação de schemas falhou (public=$has_public, schemas proibidos encontrados='${supabase_schemas}')"
    fi
  fi

  # ============================================================================
  # T2 (CA2): caminho da primeira conta pela API em 127.0.0.1
  # ============================================================================
  echo "== T2 (CA2): caminho da primeira conta pela API"
  if [ "$stack_ready" != true ]; then
    fail "T2 (CA2): impossível executar porque o stack não ficou healthy"
  else
    USER1_EMAIL="primeira@teste.local"
    USER1_PASS="SenhaPrimeira123"

    http_req POST "${API_URL}/api/auth/signup" "" "{\"email\":\"${USER1_EMAIL}\",\"password\":\"${USER1_PASS}\"}"
    if [ "$HTTP_STATUS" = "202" ]; then
      ok "T2 (CA2): POST /api/auth/signup para ${USER1_EMAIL} respondeu 202"
    else
      fail "T2 (CA2): POST /api/auth/signup esperado 202, recebeu $HTTP_STATUS ($(cat "$HTTP_BODY"))"
    fi

    confirm_token=""
    if wait_mailpit_body "$USER1_EMAIL" "$TMP/t2-mail.txt"; then
      if grep -qF "${APP_URL_TEST}/confirmar-email?token=" "$TMP/t2-mail.txt"; then
        confirm_token="$(grep -oE '/confirmar-email\?token=[A-Za-z0-9_-]+' "$TMP/t2-mail.txt" | head -n 1 | cut -d= -f2 | tr -d '\r\n')"
      fi
    fi

    if [ -n "$confirm_token" ]; then
      ok "T2 (CA2): e-mail de confirmação chegou no Mailpit com link ${APP_URL_TEST}/confirmar-email?token=..."
    else
      fail "T2 (CA2): e-mail de confirmação com link ${APP_URL_TEST}/confirmar-email?token= não encontrado no Mailpit"
    fi

    if [ -n "$confirm_token" ]; then
      http_req POST "${API_URL}/api/auth/confirm" "" "{\"token\":\"${confirm_token}\"}"
      if [ "$HTTP_STATUS" = "204" ]; then
        ok "T2 (CA2): POST /api/auth/confirm respondeu 204"
      else
        fail "T2 (CA2): POST /api/auth/confirm esperado 204, recebeu $HTTP_STATUS ($(cat "$HTTP_BODY"))"
      fi
    fi

    http_req POST "${API_URL}/api/auth/login" "" "{\"email\":\"${USER1_EMAIL}\",\"password\":\"${USER1_PASS}\"}"
    access_token=""
    refresh_token=""
    login_user_id=""
    token_sub=""
    if [ "$HTTP_STATUS" = "200" ]; then
      access_token="$(jq -r '.accessToken // ""' "$HTTP_BODY" | tr -d '\r\n')"
      refresh_token="$(jq -r '.refreshToken // ""' "$HTTP_BODY" | tr -d '\r\n')"
      login_user_id="$(jq -r '.user.id // ""' "$HTTP_BODY" | tr -d '\r\n')"
      if [ -n "$access_token" ] && [ -n "$refresh_token" ]; then
        token_sub="$(jwt_sub "$access_token")"
        ok "T2 (CA2): POST /api/auth/login respondeu 200 com accessToken e refreshToken"
      else
        fail "T2 (CA2): POST /api/auth/login 200 sem accessToken ou refreshToken ($(cat "$HTTP_BODY"))"
      fi
    else
      fail "T2 (CA2): POST /api/auth/login esperado 200, recebeu $HTTP_STATUS ($(cat "$HTTP_BODY"))"
    fi

    if [ -n "$access_token" ]; then
      http_req GET "${API_URL}/api/me" "$access_token"
      me_user_id="$(jq -r '.userId // ""' "$HTTP_BODY" 2>/dev/null | tr -d '\r\n' || true)"
      if [ "$HTTP_STATUS" = "200" ] && [ -n "$token_sub" ] && [ "$me_user_id" = "$token_sub" ] && [ "$me_user_id" = "$login_user_id" ]; then
        ok "T2 (CA2): GET /api/me respondeu 200 com userId igual ao sub do JWT ($me_user_id)"
      else
        fail "T2 (CA2): GET /api/me inválido (status=$HTTP_STATUS, userId='$me_user_id', jwt.sub='$token_sub', login.user.id='$login_user_id')"
      fi

      COMMIT_DATE="2026-12-10"
      COMMIT_TITLE="Compromisso primeira subida"
      http_req POST "${API_URL}/api/commitments" "$access_token" \
        "{\"title\":\"${COMMIT_TITLE}\",\"date\":\"${COMMIT_DATE}\",\"startTime\":\"10:00\"}"
      commit_id="$(jq -r '.id // ""' "$HTTP_BODY" 2>/dev/null | tr -d '\r\n' || true)"
      if [ "$HTTP_STATUS" = "201" ] && [ -n "$commit_id" ]; then
        ok "T2 (CA2): POST /api/commitments respondeu 201 (id=$commit_id)"
      else
        fail "T2 (CA2): POST /api/commitments esperado 201 com id, recebeu $HTTP_STATUS ($(cat "$HTTP_BODY"))"
      fi

      http_req GET "${API_URL}/api/commitments?from=${COMMIT_DATE}&to=${COMMIT_DATE}" "$access_token"
      list_len="$(jq -r 'if type == "array" then length else -1 end' "$HTTP_BODY" 2>/dev/null | tr -d '\r\n' || echo "-1")"
      first_cid="$(jq -r '.[0].commitmentId // ""' "$HTTP_BODY" 2>/dev/null | tr -d '\r\n' || true)"
      first_title="$(jq -r '.[0].title // ""' "$HTTP_BODY" 2>/dev/null | tr -d '\r\n' || true)"
      if [ "$HTTP_STATUS" = "200" ] && [ "$list_len" = "1" ] && [ "$first_cid" = "$commit_id" ] && [ "$first_title" = "$COMMIT_TITLE" ]; then
        ok "T2 (CA2): GET /api/commitments respondeu 200 com 1 compromisso correspondente"
      else
        fail "T2 (CA2): GET /api/commitments inválido (status=$HTTP_STATUS, len=$list_len, commitmentId='$first_cid', title='$first_title')"
      fi
    fi

    if [ -n "$refresh_token" ]; then
      http_req POST "${API_URL}/api/auth/logout" "" "{\"refreshToken\":\"${refresh_token}\"}"
      if [ "$HTTP_STATUS" = "204" ]; then
        ok "T2 (CA2): POST /api/auth/logout respondeu 204"
      else
        fail "T2 (CA2): POST /api/auth/logout esperado 204, recebeu $HTTP_STATUS ($(cat "$HTTP_BODY"))"
      fi

      http_req POST "${API_URL}/api/auth/refresh" "" "{\"refreshToken\":\"${refresh_token}\"}"
      if [ "$HTTP_STATUS" = "401" ]; then
        ok "T2 (CA2): POST /api/auth/refresh após logout respondeu 401"
      else
        fail "T2 (CA2): POST /api/auth/refresh após logout esperado 401, recebeu $HTTP_STATUS ($(cat "$HTTP_BODY"))"
      fi
    fi
  fi

  # ============================================================================
  # T3 (CA3): deploy/confirmar-conta.sh <email>
  # ============================================================================
  echo "== T3 (CA3): deploy/confirmar-conta.sh"
  if [ ! -f "$CONFIRM_SCRIPT" ]; then
    fail "T3 (CA3): deploy/confirmar-conta.sh não existe"
  elif [ "$stack_ready" != true ]; then
    fail "T3 (CA3): impossível executar porque o stack não ficou healthy"
  else
    USER2_EMAIL="semconfirmar@teste.local"
    USER2_EMAIL_UPPER="SEMCONFIRMAR@TESTE.LOCAL"
    USER2_PASS="SenhaSemConfirmar123"

    http_req POST "${API_URL}/api/auth/signup" "" "{\"email\":\"${USER2_EMAIL}\",\"password\":\"${USER2_PASS}\"}"
    if [ "$HTTP_STATUS" = "202" ]; then
      ok "T3 (CA3): signup da segunda conta (${USER2_EMAIL}) respondeu 202"
    else
      fail "T3 (CA3): signup da segunda conta esperado 202, recebeu $HTTP_STATUS ($(cat "$HTTP_BODY"))"
    fi

    user2_raw_token=""
    if wait_mailpit_body "$USER2_EMAIL" "$TMP/t3-mail.txt"; then
      user2_raw_token="$(grep -oE '/confirmar-email\?token=[A-Za-z0-9_-]+' "$TMP/t3-mail.txt" | head -n 1 | cut -d= -f2 | tr -d '\r\n' || true)"
    fi
    user2_pwd_hash="$(pg_query "select password_hash from app_users where lower(email) = '${USER2_EMAIL}';")"
    user2_token_hash="$(pg_query "select et.token_hash from email_tokens et join app_users u on u.id = et.user_id where lower(u.email) = '${USER2_EMAIL}' order by et.created_at desc limit 1;")"

    http_req POST "${API_URL}/api/auth/login" "" "{\"email\":\"${USER2_EMAIL}\",\"password\":\"${USER2_PASS}\"}"
    login_err_code="$(jq -r '.code // ""' "$HTTP_BODY" 2>/dev/null | tr -d '\r\n' || true)"
    if [ "$HTTP_STATUS" = "403" ] && [ "$login_err_code" = "email_not_confirmed" ]; then
      ok "T3 (CA3): login antes da confirmação respondeu 403 email_not_confirmed"
    else
      fail "T3 (CA3): login antes da confirmação esperado 403 email_not_confirmed, recebeu $HTTP_STATUS code='$login_err_code'"
    fi

    code=0
    out1="$(PORG_POSTGRES_CONTAINER="$PG_CONTAINER" bash "$CONFIRM_SCRIPT" "$USER2_EMAIL_UPPER" 2>&1)" || code=$?
    if [ "$code" -eq 0 ]; then
      ok "T3 (CA3): confirmar-conta.sh com e-mail em maiúsculas (${USER2_EMAIL_UPPER}) saiu 0"
    else
      fail "T3 (CA3): confirmar-conta.sh com e-mail em maiúsculas falhou (exit $code): $out1"
    fi
    assert_no_secret_leak "T3 (CA3) 1ª execução" "$out1" "$user2_pwd_hash" "$user2_token_hash" "$user2_raw_token"

    confirmed_at_1="$(pg_query "select coalesce(email_confirmed_at::text, '') from app_users where lower(email) = '${USER2_EMAIL}';")"
    if [ -n "$confirmed_at_1" ]; then
      ok "T3 (CA3): email_confirmed_at preenchido após confirmar-conta.sh"
    else
      fail "T3 (CA3): email_confirmed_at continuou vazio após confirmar-conta.sh"
    fi

    http_req POST "${API_URL}/api/auth/login" "" "{\"email\":\"${USER2_EMAIL}\",\"password\":\"${USER2_PASS}\"}"
    user2_access="$(jq -r '.accessToken // ""' "$HTTP_BODY" 2>/dev/null | tr -d '\r\n' || true)"
    if [ "$HTTP_STATUS" = "200" ] && [ -n "$user2_access" ]; then
      ok "T3 (CA3): login após confirmar-conta.sh respondeu 200"
    else
      fail "T3 (CA3): login após confirmar-conta.sh esperado 200, recebeu $HTTP_STATUS ($(cat "$HTTP_BODY"))"
    fi

    sleep 1
    code=0
    out2="$(PORG_POSTGRES_CONTAINER="$PG_CONTAINER" bash "$CONFIRM_SCRIPT" "$USER2_EMAIL_UPPER" 2>&1)" || code=$?
    confirmed_at_2="$(pg_query "select coalesce(email_confirmed_at::text, '') from app_users where lower(email) = '${USER2_EMAIL}';")"
    if [ "$code" -eq 0 ] && [ -n "$confirmed_at_1" ] && [ "$confirmed_at_2" = "$confirmed_at_1" ]; then
      ok "T3 (CA3): rodar confirmar-conta.sh de novo saiu 0 sem alterar email_confirmed_at"
    else
      fail "T3 (CA3): 2ª execução do confirmar-conta.sh falhou ou alterou email_confirmed_at (exit=$code, antes='$confirmed_at_1', depois='$confirmed_at_2'): $out2"
    fi
    assert_no_secret_leak "T3 (CA3) 2ª execução" "$out2" "$user2_pwd_hash" "$user2_token_hash" "$user2_raw_token"

    code=0
    out3="$(PORG_POSTGRES_CONTAINER="$PG_CONTAINER" bash "$CONFIRM_SCRIPT" "inexistente@teste.local" 2>&1)" || code=$?
    if [ "$code" -ne 0 ]; then
      ok "T3 (CA3): confirmar-conta.sh com e-mail inexistente saiu diferente de 0 (exit $code)"
    else
      fail "T3 (CA3): confirmar-conta.sh com e-mail inexistente deveria sair diferente de 0 (saiu 0): $out3"
    fi
    assert_no_secret_leak "T3 (CA3) e-mail inexistente" "$out3" "$user2_pwd_hash" "$user2_token_hash" "$user2_raw_token"
  fi
fi

if [ "$failures" -gt 0 ]; then
  echo "$failures teste(s) da V11 falharam"
  exit 1
fi
echo "todos os testes da V11 (primeira subida e confirmar-conta) passaram"
