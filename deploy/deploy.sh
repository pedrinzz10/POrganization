#!/usr/bin/env bash
# Spec V09: sobe uma tag nova da API e volta para a anterior se não ficar healthy.
# Uso (no diretório do compose, ex.: /opt/porganization): bash ./deploy.sh <nova-tag>
# O GitHub Actions copia este arquivo para /opt/porganization via SSH e o executa lá.
# Lê/grava .current_tag e a linha IMAGE_TAG do .env. HEALTH_TIMEOUT (segundos, padrão 90).
set -euo pipefail

NEW_TAG="${1:?uso: bash ./deploy.sh <nova-tag>}"
HEALTH_TIMEOUT="${HEALTH_TIMEOUT:-90}"
COMPOSE=(docker compose)

set_tag() {
  if [ -f .env ] && grep -q '^IMAGE_TAG=' .env; then
    sed -i.bak "s|^IMAGE_TAG=.*|IMAGE_TAG=$1|" .env && rm -f .env.bak
  else
    printf 'IMAGE_TAG=%s\n' "$1" >> .env
  fi
}

# Sobe só a API com a tag e espera o healthcheck (--wait) por HEALTH_TIMEOUT s
subir() {
  set_tag "$1"
  IMAGE_TAG="$1" "${COMPOSE[@]}" pull porg-api
  IMAGE_TAG="$1" "${COMPOSE[@]}" up -d --wait --wait-timeout "$HEALTH_TIMEOUT" porg-api
}

OLD_TAG=""
[ -f .current_tag ] && OLD_TAG="$(tr -d ' \t\r\n' < .current_tag)"

echo "Deploy da tag $NEW_TAG (anterior: ${OLD_TAG:-nenhuma})"
if subir "$NEW_TAG"; then
  printf '%s\n' "$NEW_TAG" > .current_tag
  echo "OK: $NEW_TAG saudável"
  exit 0
fi

echo "ERRO: $NEW_TAG não ficou healthy em ${HEALTH_TIMEOUT}s" >&2
if [ -n "$OLD_TAG" ]; then
  echo "Voltando para $OLD_TAG" >&2
  subir "$OLD_TAG" || echo "ERRO: o rollback para $OLD_TAG também falhou" >&2
else
  echo "Sem tag anterior para voltar" >&2
fi
exit 1
