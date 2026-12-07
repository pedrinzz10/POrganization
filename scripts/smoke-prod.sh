#!/usr/bin/env bash
# Spec V12 (T1 / CA1): smoke test e2e contra a API em produção na VPS e o Lynx.
# Confere:
#  - GET /api/health responde 200 com status UP e certificado TLS válido (sem -k)
#  - POST /internal/reminders/dispatch responde 404 por fora (Traefik só roteia /api)
#  - GET /actuator/env responde 404 por fora
#  - Lynx continua respondendo (HTTP < 500)
#
# Uso:
#   bash scripts/smoke-prod.sh [API_URL] [LYNX_URL]
#   API_URL=https://porg-api.lynxpdv.cloud LYNX_URL=https://api.lynxpdv.cloud bash scripts/smoke-prod.sh
set -euo pipefail

API_URL="${1:-${API_URL:-https://porg-api.lynxpdv.cloud}}"
LYNX_URL="${2:-${LYNX_URL:-https://api.lynxpdv.cloud}}"
API_URL="${API_URL%/}"
LYNX_URL="${LYNX_URL%/}"

TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT

failures=0
ok() { echo "ok: $1"; }
fail() { echo "FALHA: $1"; failures=$((failures + 1)); }

# Executa curl sem -k (TLS sempre verificado) e preenche LAST_RC, LAST_STATUS, LAST_BODY e LAST_ERR.
run_curl() {
  local method="$1" url="$2"
  : > "$TMP/body"
  : > "$TMP/err"
  LAST_RC=0
  LAST_STATUS="$(curl -sS --connect-timeout 10 --max-time 20 \
    -X "$method" \
    -o "$TMP/body" \
    -w '%{http_code}' \
    "$url" 2>"$TMP/err")" || LAST_RC=$?
  LAST_BODY="$(tr '\r\n' ' ' < "$TMP/body" | sed 's/[[:space:]]*$//')"
  LAST_ERR="$( (grep -v '^WARNING: this libcurl is Debug-enabled' "$TMP/err" || true) | tr '\r\n' ' ' | sed 's/[[:space:]]*$//')"
}

echo "== V12 T1 (CA1): smoke de produção ($API_URL | Lynx: $LYNX_URL)"

run_curl GET "${API_URL}/api/health"
if [ "$LAST_RC" -ne 0 ]; then
  fail "GET ${API_URL}/api/health falhou (curl exit ${LAST_RC}): ${LAST_ERR}"
elif [ "$LAST_STATUS" != "200" ]; then
  fail "GET ${API_URL}/api/health respondeu HTTP ${LAST_STATUS} (esperado 200)"
elif ! printf '%s' "$LAST_BODY" | grep -qE '"status"[[:space:]]*:[[:space:]]*"UP"'; then
  fail "GET ${API_URL}/api/health respondeu 200 sem status UP (body: ${LAST_BODY})"
else
  ok "GET ${API_URL}/api/health -> 200 com status UP e TLS válido"
fi

run_curl POST "${API_URL}/internal/reminders/dispatch"
if [ "$LAST_RC" -ne 0 ]; then
  fail "POST ${API_URL}/internal/reminders/dispatch falhou (curl exit ${LAST_RC}): ${LAST_ERR}"
elif [ "$LAST_STATUS" != "404" ]; then
  fail "POST ${API_URL}/internal/reminders/dispatch respondeu HTTP ${LAST_STATUS} (esperado 404)"
else
  ok "POST ${API_URL}/internal/reminders/dispatch -> 404 por fora"
fi

run_curl GET "${API_URL}/actuator/env"
if [ "$LAST_RC" -ne 0 ]; then
  fail "GET ${API_URL}/actuator/env falhou (curl exit ${LAST_RC}): ${LAST_ERR}"
elif [ "$LAST_STATUS" != "404" ]; then
  fail "GET ${API_URL}/actuator/env respondeu HTTP ${LAST_STATUS} (esperado 404)"
else
  ok "GET ${API_URL}/actuator/env -> 404 por fora"
fi

run_curl GET "${LYNX_URL}"
if [ "$LAST_RC" -ne 0 ]; then
  fail "GET ${LYNX_URL} (Lynx) falhou (curl exit ${LAST_RC}): ${LAST_ERR}"
elif ! [[ "$LAST_STATUS" =~ ^[0-9]{3}$ ]] || [ "$LAST_STATUS" -lt 100 ] || [ "$LAST_STATUS" -ge 500 ]; then
  fail "GET ${LYNX_URL} (Lynx) respondeu HTTP ${LAST_STATUS} (esperado < 500)"
else
  ok "GET ${LYNX_URL} (Lynx) -> HTTP ${LAST_STATUS} (< 500)"
fi

if [ "$failures" -gt 0 ]; then
  echo "$failures verificação(ões) do smoke de produção falharam"
  exit 1
fi
echo "smoke de produção OK ($API_URL)"
