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

# Sobe só a API com a tag e espera o healthcheck (--wait) por HEALTH_TIMEOUT s.
# O IMAGE_TAG vai por variável de ambiente (vence o .env); o .env só muda depois do sucesso.
# $2 = "rollback": o pull pode falhar (a imagem antiga costuma existir local) e o up segue assim mesmo.
# Os erros são encadeados com return 1: funções chamadas em if/|| não herdam o set -e.
subir() {
  local tag="$1" modo="${2:-deploy}"
  if ! IMAGE_TAG="$tag" "${COMPOSE[@]}" pull porg-api; then
    if [ "$modo" != "rollback" ]; then
      echo "ERRO: pull de $tag falhou" >&2
      return 1
    fi
    echo "AVISO: pull de $tag falhou; tentando com a imagem local" >&2
  fi
  IMAGE_TAG="$tag" "${COMPOSE[@]}" up -d --wait --wait-timeout "$HEALTH_TIMEOUT" porg-api || return 1
  set_tag "$tag" || return 1
  return 0
}

OLD_TAG=""
[ -f .current_tag ] && OLD_TAG="$(tr -d ' \t\r\n' < .current_tag)"

echo "Deploy da tag $NEW_TAG (anterior: ${OLD_TAG:-nenhuma})"
if subir "$NEW_TAG" && printf '%s\n' "$NEW_TAG" > .current_tag; then
  echo "OK: $NEW_TAG saudável"
  exit 0
fi

echo "ERRO: deploy de $NEW_TAG falhou (healthy em ${HEALTH_TIMEOUT}s)" >&2
if [ -n "$OLD_TAG" ]; then
  echo "Voltando para $OLD_TAG" >&2
  subir "$OLD_TAG" rollback || echo "ERRO: o rollback para $OLD_TAG também falhou" >&2
else
  echo "Sem tag anterior para voltar; o .env não foi alterado" >&2
fi
exit 1
