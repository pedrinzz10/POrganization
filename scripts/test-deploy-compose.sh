#!/usr/bin/env bash
# Spec V09: testes do Docker Compose da VPS (T1, T2), deploy/deploy.sh com rollback (T3)
# e job deploy em .github/workflows/backend.yml (T4).
# Uso: bash scripts/test-deploy-compose.sh
set -euo pipefail

ROOT="$(git rev-parse --show-toplevel)"
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT

failures=0
fail() { echo "FALHA: $1"; failures=$((failures + 1)); }
ok() { echo "ok: $1"; }

yaml_to_json() {
  local file="$1"
  if command -v yq >/dev/null 2>&1; then
    yq -o=json '.' "$file" | tr -d '\r'
  elif command -v python3 >/dev/null 2>&1; then
    python3 - "$file" <<'PY' | tr -d '\r'
import json, sys, yaml
with open(sys.argv[1], encoding="utf-8") as fh:
    data = yaml.safe_load(fh)
print(json.dumps(data, default=str))
PY
  else
    echo "ERRO: nem yq nem python3 disponíveis para ler YAML" >&2
    return 1
  fi
}

has_explicit_tag() {
  local img="$1"
  local last="${img##*/}"
  [[ "$last" == *:* ]] && [ -n "${last#*:}" ]
}

read_env_tag() {
  grep -E '^IMAGE_TAG=' "$1" 2>/dev/null | tail -n 1 | cut -d= -f2- | tr -d ' \t\r\n' || true
}

file_has_cr() {
  [ -f "$1" ] && [ "$(wc -c < "$1")" -ne "$(tr -d '\r' < "$1" | wc -c)" ]
}

file_has_tab() {
  [ -f "$1" ] && [ "$(wc -c < "$1")" -ne "$(tr -d '\t' < "$1" | wc -c)" ]
}

COMPOSE_FILE="$ROOT/deploy/docker-compose.yml"
ENV_EXAMPLE="$ROOT/deploy/.env.example"
DEPLOY_SCRIPT="$ROOT/deploy/deploy.sh"
WORKFLOW_FILE="$ROOT/.github/workflows/backend.yml"

TEST_TRAEFIK_NET="traefik_test_v09"
TEST_CERTRESOLVER="certresolver_test_v09"
TEST_IMAGE_TAG="sha-test000"

COMPOSE_JSON=""

# ==============================================================================
# T1 (CA1): docker compose config valida com .env.example; sem ports;
# porg-postgres só em porg_internal; ambas imagens com tag explícita (sem :latest no Postgres).
# ==============================================================================
if [ ! -f "$COMPOSE_FILE" ]; then
  fail "T1 (CA1): deploy/docker-compose.yml não existe"
elif [ ! -f "$ENV_EXAMPLE" ]; then
  fail "T1 (CA1): deploy/.env.example não existe"
else
  mkdir -p "$TMP/compose"
  cp "$COMPOSE_FILE" "$TMP/compose/docker-compose.yml"

  # Copia .env.example preenchendo variáveis vazias com valores fictícios e usando
  # valores sentinela para TRAEFIK_NETWORK / TRAEFIK_CERTRESOLVER (quando declaradas)
  # para provar em T2 que vêm de variáveis e não estão hardcoded.
  while IFS= read -r line || [ -n "$line" ]; do
    line="${line%$'\r'}"
    case "$line" in
      TRAEFIK_NETWORK=*)
        printf 'TRAEFIK_NETWORK=%s\n' "$TEST_TRAEFIK_NET"
        ;;
      TRAEFIK_CERTRESOLVER=*)
        printf 'TRAEFIK_CERTRESOLVER=%s\n' "$TEST_CERTRESOLVER"
        ;;
      IMAGE_TAG=)
        printf 'IMAGE_TAG=%s\n' "$TEST_IMAGE_TAG"
        ;;
      *)
        if [[ "$line" =~ ^([A-Z0-9_]+)=$ ]]; then
          printf '%s=dummy_v09\n' "${BASH_REMATCH[1]}"
        else
          printf '%s\n' "$line"
        fi
        ;;
    esac
  done < "$ENV_EXAMPLE" > "$TMP/compose/.env"

  if docker compose --project-directory "$TMP/compose" \
      -f "$TMP/compose/docker-compose.yml" \
      --env-file "$TMP/compose/.env" \
      config --format json > "$TMP/compose.json" 2> "$TMP/compose.err"; then
    COMPOSE_JSON="$TMP/compose.json"
    ok "T1 (CA1): docker compose config --format json validou com .env.example"
  else
    fail "T1 (CA1): docker compose config falhou: $(tr '\n' ' ' < "$TMP/compose.err")"
  fi
fi

if [ -n "$COMPOSE_JSON" ]; then
  has_pg="$(jq -r '.services["porg-postgres"] != null' "$COMPOSE_JSON" | tr -d '\r')"
  has_api="$(jq -r '.services["porg-api"] != null' "$COMPOSE_JSON" | tr -d '\r')"
  if [ "$has_pg" = "true" ] && [ "$has_api" = "true" ]; then
    ok "T1 (CA1): serviços porg-postgres e porg-api definidos"
  else
    fail "T1 (CA1): serviços esperados ausentes (porg-postgres=$has_pg, porg-api=$has_api)"
  fi

  ports_services="$(jq -r '[.services | to_entries[] | select((.value.ports // []) | length > 0) | .key] | join(",")' "$COMPOSE_JSON" | tr -d '\r')"
  if [ -z "$ports_services" ]; then
    ok "T1 (CA1): nenhum serviço publica ports"
  else
    fail "T1 (CA1): serviço(s) publicam ports: $ports_services"
  fi

  if [ "$has_pg" = "true" ]; then
    pg_nets="$(jq -r '(.services["porg-postgres"].networks // {}) | keys | sort | join(",")' "$COMPOSE_JSON" | tr -d '\r')"
    if [ "$pg_nets" = "porg_internal" ]; then
      ok "T1 (CA1): porg-postgres está apenas na rede porg_internal"
    else
      fail "T1 (CA1): porg-postgres deveria estar apenas em porg_internal (encontrado: '$pg_nets')"
    fi

    pg_img="$(jq -r '.services["porg-postgres"].image // ""' "$COMPOSE_JSON" | tr -d '\r')"
    if [[ "$pg_img" =~ (^|/)postgres:17\.([0-9]+)-alpine$ ]] && [ "$((10#${BASH_REMATCH[2]}))" -ge 12 ]; then
      ok "T1 (CA1): imagem do porg-postgres é postgres:17.12-alpine ou mais nova da linha 17 ($pg_img)"
    else
      fail "T1 (CA1): imagem do porg-postgres deve ser postgres:17.12-alpine ou mais nova da linha 17 (encontrado: '$pg_img')"
    fi
  fi

  if [ "$has_api" = "true" ]; then
    api_img="$(jq -r '.services["porg-api"].image // ""' "$COMPOSE_JSON" | tr -d '\r')"
    if has_explicit_tag "$api_img"; then
      ok "T1 (CA1): imagem do porg-api tem tag explícita ($api_img)"
    else
      fail "T1 (CA1): imagem do porg-api sem tag explícita ('$api_img')"
    fi

    api_has_internal="$(jq -r '(.services["porg-api"].networks // {}) | has("porg_internal")' "$COMPOSE_JSON" | tr -d '\r')"
    api_has_traefik_ext="$(jq -r --arg net "$TEST_TRAEFIK_NET" '
      . as $root |
      (.services["porg-api"].networks // {}) | keys |
      map(select(. != "porg_internal")) |
      any(. as $k | ($root.networks[$k].external == true) and (($root.networks[$k].name // $k) == $net))
    ' "$COMPOSE_JSON" | tr -d '\r')"
    if [ "$api_has_internal" = "true" ] && [ "$api_has_traefik_ext" = "true" ]; then
      ok "T1 (CA1): porg-api está em porg_internal e na rede externa do Traefik"
    else
      fail "T1 (CA1): redes do porg-api incompletas (porg_internal=$api_has_internal, traefik_external=$api_has_traefik_ext)"
    fi
  fi
fi

# ==============================================================================
# T2 (CA2): labels do Traefik na API (traefik.docker.network, Host + PathPrefix,
# entrypoints=websecure, certresolver por variável); mem_limit e healthcheck nos dois serviços.
# ==============================================================================
if [ -z "$COMPOSE_JSON" ]; then
  fail "T2 (CA2): impossível validar labels, mem_limit e healthcheck sem docker-compose.yml válido"
else
  traefik_enable="$(jq -r '.services["porg-api"].labels["traefik.enable"] // ""' "$COMPOSE_JSON" | tr -d '\r')"
  if [ "$traefik_enable" = "true" ]; then
    ok "T2 (CA2): label traefik.enable=true presente"
  else
    fail "T2 (CA2): label traefik.enable=true ausente (encontrado: '$traefik_enable')"
  fi

  traefik_net_label="$(jq -r '.services["porg-api"].labels["traefik.docker.network"] // ""' "$COMPOSE_JSON" | tr -d '\r')"
  if [ "$traefik_net_label" = "$TEST_TRAEFIK_NET" ]; then
    ok "T2 (CA2): label traefik.docker.network usa \${TRAEFIK_NETWORK}"
  else
    fail "T2 (CA2): label traefik.docker.network ausente ou não usa \${TRAEFIK_NETWORK} (encontrado: '$traefik_net_label')"
  fi

  router_name="$(jq -r '
    (.services["porg-api"].labels // {}) | to_entries |
    map(select(.key | test("^traefik\\.http\\.routers\\.[^.]+\\.rule$"))) |
    .[0].key // "" |
    sub("^traefik\\.http\\.routers\\."; "") | sub("\\.rule$"; "")
  ' "$COMPOSE_JSON" | tr -d '\r')"

  if [ -z "$router_name" ]; then
    fail "T2 (CA2): nenhuma label traefik.http.routers.<nome>.rule encontrada na API"
  else
    rule_val="$(jq -r --arg r "$router_name" '.services["porg-api"].labels["traefik.http.routers.\($r).rule"] // ""' "$COMPOSE_JSON" | tr -d '\r')"
    expected_host='Host(`porg-api.lynxpdv.cloud`)'
    expected_path='PathPrefix(`/api`)'
    if [[ "$rule_val" == *"$expected_host"* ]] && [[ "$rule_val" == *"$expected_path"* ]] && [[ "$rule_val" == *"&&"* ]]; then
      ok "T2 (CA2): regra do Traefik contém Host(\`porg-api.lynxpdv.cloud\`) && PathPrefix(\`/api\`)"
    else
      fail "T2 (CA2): regra do Traefik inválida ('$rule_val')"
    fi

    ep_val="$(jq -r --arg r "$router_name" '.services["porg-api"].labels["traefik.http.routers.\($r).entrypoints"] // ""' "$COMPOSE_JSON" | tr -d '\r')"
    if [[ ",$ep_val," == *",websecure,"* ]]; then
      ok "T2 (CA2): entrypoints inclui websecure"
    else
      fail "T2 (CA2): entrypoints deveria ser websecure (encontrado: '$ep_val')"
    fi

    cr_val="$(jq -r --arg r "$router_name" '.services["porg-api"].labels["traefik.http.routers.\($r).tls.certresolver"] // ""' "$COMPOSE_JSON" | tr -d '\r')"
    if [ "$cr_val" = "$TEST_CERTRESOLVER" ]; then
      ok "T2 (CA2): tls.certresolver usa \${TRAEFIK_CERTRESOLVER}"
    else
      fail "T2 (CA2): tls.certresolver ausente ou hardcoded (esperado '$TEST_CERTRESOLVER', encontrado: '$cr_val')"
    fi
  fi

  pg_traefik_enable="$(jq -r '.services["porg-postgres"].labels["traefik.enable"] // ""' "$COMPOSE_JSON" | tr -d '\r')"
  if [ "$pg_traefik_enable" = "false" ]; then
    ok "T2 (CA2): porg-postgres tem label traefik.enable=false"
  else
    fail "T2 (CA2): porg-postgres deve ter label traefik.enable=false (encontrado: '$pg_traefik_enable')"
  fi

  api_internal_dispatch="$(jq -r '.services["porg-api"].environment.INTERNAL_DISPATCH // ""' "$COMPOSE_JSON" | tr -d '\r')"
  if [ "$api_internal_dispatch" = "true" ]; then
    ok "T2 (CA2): porg-api define INTERNAL_DISPATCH=\"true\""
  else
    fail "T2 (CA2): porg-api deve definir INTERNAL_DISPATCH=\"true\" (encontrado: '$api_internal_dispatch')"
  fi

  # Login próprio (V01): a API não sobe sem a chave e o issuer; o Supabase não é mais lido
  for var in AUTH_JWT_PRIVATE_KEY AUTH_ISSUER; do
    if jq -e --arg v "$var" '.services["porg-api"].environment | has($v)' "$COMPOSE_JSON" >/dev/null; then
      ok "T2 (CA2): porg-api recebe $var"
    else
      fail "T2 (CA2): porg-api deve receber $var (a API não sobe sem ela)"
    fi
    if grep -qE "^${var}=" "$ENV_EXAMPLE"; then
      ok "T2 (CA2): deploy/.env.example declara $var"
    else
      fail "T2 (CA2): deploy/.env.example deve declarar $var"
    fi
  done
  supabase_vars="$(jq -r '.services["porg-api"].environment | keys[] | select(startswith("SUPABASE_"))' "$COMPOSE_JSON" | tr -d '\r')"
  if [ -z "$supabase_vars" ] && ! grep -qE '^SUPABASE_' "$ENV_EXAMPLE"; then
    ok "T2 (CA2): nada de SUPABASE_* no compose nem no .env.example"
  else
    fail "T2 (CA2): SUPABASE_* não é mais lido pela API (encontrado: ${supabase_vars:-no .env.example})"
  fi

  for svc in porg-postgres porg-api; do
    has_mem="$(jq -r --arg s "$svc" '(.services[$s].mem_limit // 0) | tostring | tonumber > 0' "$COMPOSE_JSON" 2>/dev/null | tr -d '\r' || echo "false")"
    has_hc="$(jq -r --arg s "$svc" '(.services[$s].healthcheck.test // []) | length > 0' "$COMPOSE_JSON" | tr -d '\r')"
    if [ "$has_mem" = "true" ] && [ "$has_hc" = "true" ]; then
      ok "T2 (CA2): $svc tem mem_limit e healthcheck"
    else
      fail "T2 (CA2): $svc sem mem_limit ou healthcheck (mem_limit=$has_mem, healthcheck=$has_hc)"
    fi
  done
fi

# ==============================================================================
# T3 (CA3): deploy/deploy.sh com docker falso no PATH.
# Contrato esperado: bash deploy/deploy.sh <nova-tag> no diretório do compose,
# lendo/gravando .current_tag, esperando healthcheck (padrão 90s, sobrescrevível por HEALTH_TIMEOUT),
# e fazendo rollback para a tag de .current_tag em caso de falha.
# ==============================================================================
if [ ! -f "$DEPLOY_SCRIPT" ]; then
  fail "T3 (CA3): deploy/deploy.sh não existe"
else
  if grep -qE '(^|[^0-9])90([^0-9]|$)' "$DEPLOY_SCRIPT"; then
    ok "T3 (CA3): deploy/deploy.sh referencia timeout de 90 s"
  else
    fail "T3 (CA3): deploy/deploy.sh não referencia timeout de 90 s"
  fi

  # Verificações de encoding e escapes em deploy/deploy.sh (sem CR/TAB literais,
  # printf/tr usando escapes \n, \t, \r em vez de caracteres de controle, e eol i/lf no git).
  if file_has_cr "$DEPLOY_SCRIPT"; then
    fail "T3 (CA3): deploy/deploy.sh contém byte CR literal"
  else
    ok "T3 (CA3): deploy/deploy.sh não contém byte CR literal"
  fi

  if file_has_tab "$DEPLOY_SCRIPT"; then
    fail "T3 (CA3): deploy/deploy.sh contém byte TAB literal"
  else
    ok "T3 (CA3): deploy/deploy.sh não contém byte TAB literal"
  fi

  bad_escape_lines=()
  line_no=0
  while IFS= read -r raw_line || [ -n "$raw_line" ]; do
    line_no=$((line_no + 1))
    # Ignora comentários
    [[ "$raw_line" =~ ^[[:space:]]*# ]] && continue
    if [[ "$raw_line" =~ (^|[[:space:]\;\&\|\(])printf[[:space:]] ]]; then
      sq_only="${raw_line//[^\']/}"
      if [ $(( ${#sq_only} % 2 )) -ne 0 ] || [[ "$raw_line" != *'\n'* ]]; then
        bad_escape_lines+=("linha $line_no (printf)")
      fi
    fi
    if [[ "$raw_line" =~ (^|[[:space:]\;\&\|\(])tr[[:space:]] ]]; then
      sq_only="${raw_line//[^\']/}"
      if [ $(( ${#sq_only} % 2 )) -ne 0 ] \
        || [[ "$raw_line" != *'\t'* ]] \
        || [[ "$raw_line" != *'\r'* ]] \
        || [[ "$raw_line" != *'\n'* ]]; then
        bad_escape_lines+=("linha $line_no (tr)")
      fi
    fi
  done < "$DEPLOY_SCRIPT"

  if [ "${#bad_escape_lines[@]}" -eq 0 ]; then
    ok "T3 (CA3): cada printf/tr em deploy/deploy.sh usa escapes (\\n, \\t, \\r) em vez de caracteres de controle"
  else
    fail "T3 (CA3): printf/tr com caractere de controle ou sem escape em deploy/deploy.sh: ${bad_escape_lines[*]}"
  fi

  eol_info="$(git -C "$ROOT" ls-files --eol deploy/deploy.sh 2>/dev/null | tr -d '\r' || true)"
  if [[ "$eol_info" == i/lf[[:space:]]* ]]; then
    ok "T3 (CA3): git ls-files --eol deploy/deploy.sh mostra i/lf"
  else
    fail "T3 (CA3): git ls-files --eol deploy/deploy.sh deveria mostrar i/lf (encontrado: '$eol_info')"
  fi

  FAKEBIN="$TMP/fakebin"
  mkdir -p "$FAKEBIN"
  REAL_SLEEP="$(command -v sleep)"

  cat > "$FAKEBIN/sleep" <<EOF
#!/usr/bin/env bash
exec "$REAL_SLEEP" 0.02
EOF
  chmod +x "$FAKEBIN/sleep"

  cat > "$FAKEBIN/docker" <<'EOF'
#!/usr/bin/env bash
set -euo pipefail
effective_tag="${IMAGE_TAG:-}"
if [ -z "$effective_tag" ] && [ -f .env ]; then
  effective_tag="$(grep -E '^IMAGE_TAG=' .env | tail -n 1 | cut -d= -f2- | tr -d '\r' || true)"
fi
printf 'tag=%s args=%s\n' "$effective_tag" "$*" >> "$FAKE_DOCKER_LOG"

args=" $* "
if [[ "$args" == *" compose "* ]] && [[ "$args" == *" up "* ]]; then
  printf '%s\n' "$effective_tag" > "$FAKE_DOCKER_RUNNING_TAG"
  if [[ "$args" == *" --wait"* ]] && [ "${FAKE_HEALTH_MODE:-healthy}" = "unhealthy" ] && [ "$effective_tag" = "${FAKE_BAD_TAG:-}" ]; then
    exit 1
  fi
  exit 0
fi

if [[ "$args" == *" compose "* ]] && [[ "$args" == *" pull "* ]]; then
  if [ -n "${FAKE_PULL_FAIL_TAG:-}" ] && [ "$effective_tag" = "$FAKE_PULL_FAIL_TAG" ]; then
    echo "erro simulado no pull de $effective_tag" >&2
    exit 1
  fi
  exit 0
fi

if [[ "$args" == *" compose "* ]] && [[ "$args" == *" ps "* ]]; then
  if [[ "$args" == *" -q"* ]]; then
    echo "fake-porg-api-cid"
    exit 0
  fi
  running="$(cat "$FAKE_DOCKER_RUNNING_TAG" 2>/dev/null || true)"
  status="healthy"
  if [ "${FAKE_HEALTH_MODE:-healthy}" = "unhealthy" ] && [ "$running" = "${FAKE_BAD_TAG:-}" ]; then
    status="unhealthy"
  fi
  if [[ "$args" == *" json "* ]]; then
    printf '{"Service":"porg-api","Health":"%s"}\n' "$status"
  else
    echo "$status"
  fi
  exit 0
fi

if [ "${1:-}" = "inspect" ] || [[ "$args" == *" container inspect "* ]]; then
  running="$(cat "$FAKE_DOCKER_RUNNING_TAG" 2>/dev/null || true)"
  if [ "${FAKE_HEALTH_MODE:-healthy}" = "unhealthy" ] && [ "$running" = "${FAKE_BAD_TAG:-}" ]; then
    echo "unhealthy"
  else
    echo "healthy"
  fi
  exit 0
fi

exit 0
EOF
  chmod +x "$FAKEBIN/docker"

  # T3a: tag nova healthy -> .current_tag atualizado e saída 0
  T3A_DIR="$TMP/t3-healthy"
  mkdir -p "$T3A_DIR"
  cp "$DEPLOY_SCRIPT" "$T3A_DIR/deploy.sh"
  [ -f "$COMPOSE_FILE" ] && cp "$COMPOSE_FILE" "$T3A_DIR/docker-compose.yml" || touch "$T3A_DIR/docker-compose.yml"
  printf 'IMAGE_TAG=sha-old111\n' > "$T3A_DIR/.env"
  printf 'sha-old111\n' > "$T3A_DIR/.current_tag"

  t3a_code=0
  (
    cd "$T3A_DIR"
    PATH="$FAKEBIN:$PATH" \
    FAKE_DOCKER_LOG="$TMP/t3a.log" \
    FAKE_DOCKER_RUNNING_TAG="$TMP/t3a.running" \
    FAKE_HEALTH_MODE="healthy" \
    FAKE_BAD_TAG="sha-bad333" \
    HEALTH_TIMEOUT=2 \
    bash ./deploy.sh sha-new222
  ) >"$TMP/t3a.out" 2>&1 || t3a_code=$?

  t3a_tag="$(tr -d ' \t\r\n' < "$T3A_DIR/.current_tag" 2>/dev/null || true)"
  if [ "$t3a_code" -eq 0 ] && [ "$t3a_tag" = "sha-new222" ] && grep -qE '^tag=sha-new222 args=.*compose (.* )?up( |$)' "$TMP/t3a.log" 2>/dev/null; then
    ok "T3 (CA3): tag nova healthy atualiza .current_tag e sai 0"
  else
    fail "T3 (CA3): cenário healthy falhou (exit=$t3a_code, .current_tag='$t3a_tag')"
  fi

  # T3b: tag nova sempre unhealthy -> rollback para tag antiga e saída != 0
  T3B_DIR="$TMP/t3-unhealthy"
  mkdir -p "$T3B_DIR"
  cp "$DEPLOY_SCRIPT" "$T3B_DIR/deploy.sh"
  [ -f "$COMPOSE_FILE" ] && cp "$COMPOSE_FILE" "$T3B_DIR/docker-compose.yml" || touch "$T3B_DIR/docker-compose.yml"
  printf 'IMAGE_TAG=sha-old111\n' > "$T3B_DIR/.env"
  printf 'sha-old111\n' > "$T3B_DIR/.current_tag"

  t3b_code=0
  (
    cd "$T3B_DIR"
    PATH="$FAKEBIN:$PATH" \
    FAKE_DOCKER_LOG="$TMP/t3b.log" \
    FAKE_DOCKER_RUNNING_TAG="$TMP/t3b.running" \
    FAKE_HEALTH_MODE="unhealthy" \
    FAKE_BAD_TAG="sha-bad333" \
    HEALTH_TIMEOUT=2 \
    bash ./deploy.sh sha-bad333
  ) >"$TMP/t3b.out" 2>&1 || t3b_code=$?

  t3b_tag="$(tr -d ' \t\r\n' < "$T3B_DIR/.current_tag" 2>/dev/null || true)"
  t3b_env_tag="$(read_env_tag "$T3B_DIR/.env")"
  first_up="$(grep -E 'args=.*compose (.* )?up( |$)' "$TMP/t3b.log" 2>/dev/null | head -n 1 || true)"
  last_up="$(grep -E 'args=.*compose (.* )?up( |$)' "$TMP/t3b.log" 2>/dev/null | tail -n 1 || true)"

  if [ "$t3b_code" -ne 0 ] \
    && [ "$t3b_tag" = "sha-old111" ] \
    && [[ "$first_up" == tag=sha-bad333* ]] \
    && [[ "$last_up" == tag=sha-old111* ]]; then
    ok "T3 (CA3): tag nova unhealthy faz rollback para tag antiga e sai diferente de 0"
  else
    fail "T3 (CA3): cenário unhealthy/rollback falhou (exit=$t3b_code, .current_tag='$t3b_tag', first_up='$first_up', last_up='$last_up')"
  fi

  if [ "$t3b_env_tag" = "sha-old111" ]; then
    ok "T3 (CA3): após rollback, IMAGE_TAG no .env volta para sha-old111"
  else
    fail "T3 (CA3): após rollback, IMAGE_TAG no .env deveria ser sha-old111 (encontrado: '$t3b_env_tag')"
  fi

  # T3c (a): compose pull falhando para a tag nova -> sai != 0, não grava .current_tag e .env mantém tag anterior
  T3C_DIR="$TMP/t3-pull-fail-new"
  mkdir -p "$T3C_DIR"
  cp "$DEPLOY_SCRIPT" "$T3C_DIR/deploy.sh"
  [ -f "$COMPOSE_FILE" ] && cp "$COMPOSE_FILE" "$T3C_DIR/docker-compose.yml" || touch "$T3C_DIR/docker-compose.yml"
  printf 'IMAGE_TAG=sha-old111\n' > "$T3C_DIR/.env"
  printf 'sha-old111\n' > "$T3C_DIR/.current_tag"

  t3c_code=0
  (
    cd "$T3C_DIR"
    PATH="$FAKEBIN:$PATH" \
    FAKE_DOCKER_LOG="$TMP/t3c.log" \
    FAKE_DOCKER_RUNNING_TAG="$TMP/t3c.running" \
    FAKE_HEALTH_MODE="healthy" \
    FAKE_PULL_FAIL_TAG="sha-nopull" \
    HEALTH_TIMEOUT=2 \
    bash ./deploy.sh sha-nopull
  ) >"$TMP/t3c.out" 2>&1 || t3c_code=$?

  t3c_tag="$(tr -d ' \t\r\n' < "$T3C_DIR/.current_tag" 2>/dev/null || true)"
  t3c_env_tag="$(read_env_tag "$T3C_DIR/.env")"
  if [ "$t3c_code" -ne 0 ] && [ "$t3c_tag" = "sha-old111" ] && [ "$t3c_env_tag" = "sha-old111" ]; then
    ok "T3 (CA3): pull falhando para tag nova sai != 0, preserva .current_tag e IMAGE_TAG no .env"
  else
    fail "T3 (CA3): pull falhando para tag nova falhou (exit=$t3c_code, .current_tag='$t3c_tag', .env IMAGE_TAG='$t3c_env_tag')"
  fi

  # T3d (b): rollback quando pull da tag antiga falha, mas a imagem já existe localmente
  T3D_DIR="$TMP/t3-rollback-pull-fail-old"
  mkdir -p "$T3D_DIR"
  cp "$DEPLOY_SCRIPT" "$T3D_DIR/deploy.sh"
  [ -f "$COMPOSE_FILE" ] && cp "$COMPOSE_FILE" "$T3D_DIR/docker-compose.yml" || touch "$T3D_DIR/docker-compose.yml"
  printf 'IMAGE_TAG=sha-old111\n' > "$T3D_DIR/.env"
  printf 'sha-old111\n' > "$T3D_DIR/.current_tag"

  t3d_code=0
  (
    cd "$T3D_DIR"
    PATH="$FAKEBIN:$PATH" \
    FAKE_DOCKER_LOG="$TMP/t3d.log" \
    FAKE_DOCKER_RUNNING_TAG="$TMP/t3d.running" \
    FAKE_HEALTH_MODE="unhealthy" \
    FAKE_BAD_TAG="sha-bad333" \
    FAKE_PULL_FAIL_TAG="sha-old111" \
    HEALTH_TIMEOUT=2 \
    bash ./deploy.sh sha-bad333
  ) >"$TMP/t3d.out" 2>&1 || t3d_code=$?

  t3d_tag="$(tr -d ' \t\r\n' < "$T3D_DIR/.current_tag" 2>/dev/null || true)"
  t3d_env_tag="$(read_env_tag "$T3D_DIR/.env")"
  t3d_first_up="$(grep -E 'args=.*compose (.* )?up( |$)' "$TMP/t3d.log" 2>/dev/null | head -n 1 || true)"
  t3d_last_up="$(grep -E 'args=.*compose (.* )?up( |$)' "$TMP/t3d.log" 2>/dev/null | tail -n 1 || true)"

  if [ "$t3d_code" -ne 0 ] \
    && [ "$t3d_tag" = "sha-old111" ] \
    && [ "$t3d_env_tag" = "sha-old111" ] \
    && [[ "$t3d_first_up" == tag=sha-bad333* ]] \
    && [[ "$t3d_last_up" == tag=sha-old111* ]]; then
    ok "T3 (CA3): rollback sobe tag antiga mesmo quando pull da tag antiga falha"
  else
    fail "T3 (CA3): rollback com pull da tag antiga falhando falhou (exit=$t3d_code, .current_tag='$t3d_tag', .env='$t3d_env_tag', first_up='$t3d_first_up', last_up='$t3d_last_up')"
  fi

  # T3e (d): primeiro deploy sem .current_tag que falha não deixa .env apontando para a tag quebrada
  T3E_DIR="$TMP/t3-first-deploy-fail"
  mkdir -p "$T3E_DIR"
  cp "$DEPLOY_SCRIPT" "$T3E_DIR/deploy.sh"
  [ -f "$COMPOSE_FILE" ] && cp "$COMPOSE_FILE" "$T3E_DIR/docker-compose.yml" || touch "$T3E_DIR/docker-compose.yml"
  printf 'IMAGE_TAG=latest\n' > "$T3E_DIR/.env"

  t3e_code=0
  (
    cd "$T3E_DIR"
    PATH="$FAKEBIN:$PATH" \
    FAKE_DOCKER_LOG="$TMP/t3e.log" \
    FAKE_DOCKER_RUNNING_TAG="$TMP/t3e.running" \
    FAKE_HEALTH_MODE="unhealthy" \
    FAKE_BAD_TAG="sha-bad333" \
    HEALTH_TIMEOUT=2 \
    bash ./deploy.sh sha-bad333
  ) >"$TMP/t3e.out" 2>&1 || t3e_code=$?

  t3e_env_tag="$(read_env_tag "$T3E_DIR/.env")"
  if [ "$t3e_code" -ne 0 ] && [ ! -f "$T3E_DIR/.current_tag" ] && [ "$t3e_env_tag" != "sha-bad333" ]; then
    ok "T3 (CA3): primeiro deploy sem .current_tag que falha não deixa .env na tag quebrada"
  else
    fail "T3 (CA3): primeiro deploy sem .current_tag que falha deixou estado inválido (exit=$t3e_code, has_current_tag=$([ -f "$T3E_DIR/.current_tag" ] && echo yes || echo no), .env IMAGE_TAG='$t3e_env_tag')"
  fi

  # T3f: .current_tag gravado com CRLF ("sha-old111\r\n") e tag nova unhealthy ->
  # rollback chama docker falso com tag exata "sha-old111" (sem \r) e .env termina com IMAGE_TAG=sha-old111 sem \r.
  # Normaliza CR ao copiar deploy.sh para reproduzir exatamente o arquivo com i/lf (como no git/Linux).
  T3F_DIR="$TMP/t3-crlf-current-tag"
  mkdir -p "$T3F_DIR"
  tr -d '\r' < "$DEPLOY_SCRIPT" > "$T3F_DIR/deploy.sh"
  [ -f "$COMPOSE_FILE" ] && cp "$COMPOSE_FILE" "$T3F_DIR/docker-compose.yml" || touch "$T3F_DIR/docker-compose.yml"
  printf 'IMAGE_TAG=sha-old111\n' > "$T3F_DIR/.env"
  printf 'sha-old111\r\n' > "$T3F_DIR/.current_tag"

  t3f_code=0
  (
    cd "$T3F_DIR"
    PATH="$FAKEBIN:$PATH" \
    FAKE_DOCKER_LOG="$TMP/t3f.log" \
    FAKE_DOCKER_RUNNING_TAG="$TMP/t3f.running" \
    FAKE_HEALTH_MODE="unhealthy" \
    FAKE_BAD_TAG="sha-bad333" \
    HEALTH_TIMEOUT=2 \
    bash ./deploy.sh sha-bad333
  ) >"$TMP/t3f.out" 2>&1 || t3f_code=$?

  t3f_last_up="$(grep -E 'args=.*compose (.* )?up( |$)' "$TMP/t3f.log" 2>/dev/null | tail -n 1 || true)"
  t3f_log_has_cr=false
  file_has_cr "$TMP/t3f.log" && t3f_log_has_cr=true
  t3f_env_has_cr=false
  file_has_cr "$T3F_DIR/.env" && t3f_env_has_cr=true
  t3f_env_exact=false
  LC_ALL=C grep -qx 'IMAGE_TAG=sha-old111' "$T3F_DIR/.env" 2>/dev/null && t3f_env_exact=true

  if [ "$t3f_code" -ne 0 ] \
    && [[ "$t3f_last_up" == "tag=sha-old111 args="* ]] \
    && [ "$t3f_log_has_cr" = "false" ] \
    && [ "$t3f_env_has_cr" = "false" ] \
    && [ "$t3f_env_exact" = "true" ]; then
    ok "T3 (CA3): .current_tag com CRLF faz rollback com tag exata sha-old111 (sem CR) no docker e no .env"
  else
    fail "T3 (CA3): .current_tag com CRLF falhou no rollback (exit=$t3f_code, log_cr=$t3f_log_has_cr, env_cr=$t3f_env_has_cr, env_exact=$t3f_env_exact)"
  fi
fi

# ==============================================================================
# T4 (CA4): .github/workflows/backend.yml tem job deploy com needs dos jobs de teste,
# if com refs/heads/main, push e vars.VPS_DEPLOY_ENABLED, permissions packages: write,
# e uso dos secrets VPS_HOST, VPS_USER, VPS_SSH_KEY e GITHUB_TOKEN.
# ==============================================================================
if [ ! -f "$WORKFLOW_FILE" ]; then
  fail "T4 (CA4): .github/workflows/backend.yml não existe"
else
  wf_json="$TMP/backend-workflow.json"
  yaml_to_json "$WORKFLOW_FILE" > "$wf_json"

  wf_cancel="$(jq -r '.concurrency["cancel-in-progress"] | tostring' "$wf_json" | tr -d '\r')"
  if [ "$wf_cancel" = "false" ] \
    || [[ "$wf_cancel" == *"github.ref != 'refs/heads/main'"* ]] \
    || [[ "$wf_cancel" == *'github.ref != "refs/heads/main"'* ]]; then
    ok "T4 (CA4): concurrency do workflow não cancela execuções em andamento na main ($wf_cancel)"
  else
    fail "T4 (CA4): concurrency do workflow não pode ter cancel-in-progress true incondicional na main (encontrado: '$wf_cancel')"
  fi

  has_deploy="$(jq -r '.jobs.deploy != null' "$wf_json" | tr -d '\r')"
  if [ "$has_deploy" != "true" ]; then
    fail "T4 (CA4): job 'deploy' não encontrado em .github/workflows/backend.yml"
  else
    ok "T4 (CA4): job 'deploy' existe em .github/workflows/backend.yml"

    needs_ok="$(jq -r '
      ((.jobs.deploy.needs // []) | if type == "array" then . else [.] end) as $n |
      (($n | index("backend")) != null) and (($n | index("docker")) != null)
    ' "$wf_json" | tr -d '\r')"
    if [ "$needs_ok" = "true" ]; then
      ok "T4 (CA4): job deploy depende dos jobs de teste (backend e docker)"
    else
      actual_needs="$(jq -c '.jobs.deploy.needs // []' "$wf_json" | tr -d '\r')"
      fail "T4 (CA4): job deploy precisa de needs com backend e docker (encontrado: $actual_needs)"
    fi

    deploy_if="$(jq -r '.jobs.deploy.if // ""' "$wf_json" | tr -d '\r')"
    if [[ "$deploy_if" == *"refs/heads/main"* ]] \
      && [[ "$deploy_if" == *"push"* ]] \
      && [[ "$deploy_if" == *"vars.VPS_DEPLOY_ENABLED"* ]] \
      && [[ "$deploy_if" != *"always()"* ]]; then
      ok "T4 (CA4): condição if do job deploy exige push em refs/heads/main e vars.VPS_DEPLOY_ENABLED"
    else
      fail "T4 (CA4): condição if do job deploy incompleta (encontrado: '$deploy_if')"
    fi

    pkg_perm="$(jq -r '.jobs.deploy.permissions.packages // .permissions.packages // ""' "$wf_json" | tr -d '\r')"
    if [ "$pkg_perm" = "write" ]; then
      ok "T4 (CA4): permissions packages: write configurado"
    else
      fail "T4 (CA4): permissions packages: write ausente (encontrado: '$pkg_perm')"
    fi

    deploy_raw="$(jq -c '.jobs.deploy' "$wf_json" | tr -d '\r')"
    missing_secrets=()
    for sec in VPS_HOST VPS_USER VPS_SSH_KEY; do
      if [[ "$deploy_raw" != *"secrets.$sec"* ]]; then
        missing_secrets+=("secrets.$sec")
      fi
    done
    if [[ "$deploy_raw" != *"secrets.GITHUB_TOKEN"* ]] && [[ "$deploy_raw" != *"github.token"* ]]; then
      missing_secrets+=("GITHUB_TOKEN")
    fi

    if [ "${#missing_secrets[@]}" -eq 0 ]; then
      ok "T4 (CA4): job deploy usa secrets VPS_HOST, VPS_USER, VPS_SSH_KEY e GITHUB_TOKEN"
    else
      fail "T4 (CA4): job deploy não referencia segredo(s) esperado(s): ${missing_secrets[*]}"
    fi
  fi
fi

if [ "$failures" -gt 0 ]; then
  echo "$failures teste(s) da V09 falharam"
  exit 1
fi
echo "todos os testes da V09 (compose, deploy.sh e workflow) passaram"
