#!/usr/bin/env bash
# Restaura o último snapshot restic num Postgres descartável e compara as contagens
# de linhas de cada tabela com o banco de origem. Sai com erro se houver diferença.
# Variáveis: RESTIC_REPOSITORY, RESTIC_PASSWORD e opcionais POSTGRES_CONTAINER, POSTGRES_USER,
# POSTGRES_DB. Sem POSTGRES_USER/POSTGRES_DB, usa os do próprio container de origem (lidos de
# dentro dele, como o deploy/confirmar-conta.sh); definidos no ambiente, eles valem no lugar.
# Opcional: BEFORE_COMPARE_HOOK (script executado com o nome do container restaurado em $1,
# depois do pg_restore e antes da comparação; usado nos testes).
set -euo pipefail

POSTGRES_CONTAINER="${POSTGRES_CONTAINER:-porg-postgres}"
: "${RESTIC_REPOSITORY:?RESTIC_REPOSITORY não definido}"
: "${RESTIC_PASSWORD:?RESTIC_PASSWORD não definido}"
export RESTIC_REPOSITORY RESTIC_PASSWORD

# Usuário e banco: os do ambiente, se definidos; senão os do container de origem (expandidos lá dentro)
if [ -z "${POSTGRES_USER:-}" ]; then
  POSTGRES_USER="$(docker exec "$POSTGRES_CONTAINER" sh -c 'printf "%s" "${POSTGRES_USER:-postgres}"')"
fi
if [ -z "${POSTGRES_DB:-}" ]; then
  POSTGRES_DB="$(docker exec -e "PORG_USER=$POSTGRES_USER" "$POSTGRES_CONTAINER"     sh -c 'printf "%s" "${POSTGRES_DB:-$PORG_USER}"')"
fi

RESTORE_CONTAINER="porg-restore-check-$$"
WORK="$(mktemp -d)"
cleanup() {
  docker rm -f "$RESTORE_CONTAINER" >/dev/null 2>&1 || true
  rm -rf "$WORK"
}
trap cleanup EXIT

CONTAGEM_SQL="SELECT table_name || '=' || (xpath('/row/c/text()', query_to_xml(format('SELECT count(*) AS c FROM %I.%I', table_schema, table_name), false, true, '')))[1]::text FROM information_schema.tables WHERE table_schema = 'public' AND table_type = 'BASE TABLE' ORDER BY table_name"

contagens() {
  docker exec "$1" psql -At -U "$POSTGRES_USER" -d "$POSTGRES_DB" -c "$CONTAGEM_SQL"
}

echo "restaurando o último snapshot"
restic restore latest --tag porganization --target "$WORK/restore"
dump="$(find "$WORK/restore" -name 'porg-*.dump' | sort | tail -n 1)"
[ -n "$dump" ] || { echo "dump não encontrado no snapshot" >&2; exit 1; }

# Container descartável, sem portas publicadas
docker run -d --name "$RESTORE_CONTAINER" \
  -e POSTGRES_USER="$POSTGRES_USER" -e POSTGRES_DB="$POSTGRES_DB" \
  -e POSTGRES_HOST_AUTH_METHOD=trust postgres:17 >/dev/null
for _ in $(seq 1 60); do
  docker exec "$RESTORE_CONTAINER" pg_isready -h 127.0.0.1 -U "$POSTGRES_USER" -d "$POSTGRES_DB" >/dev/null 2>&1 && break
  sleep 1
done
docker exec "$RESTORE_CONTAINER" pg_isready -h 127.0.0.1 -U "$POSTGRES_USER" -d "$POSTGRES_DB" >/dev/null

docker exec -i "$RESTORE_CONTAINER" pg_restore -U "$POSTGRES_USER" -d "$POSTGRES_DB" \
  --no-owner --clean --if-exists < "$dump"

if [ -n "${BEFORE_COMPARE_HOOK:-}" ]; then
  "$BEFORE_COMPARE_HOOK" "$RESTORE_CONTAINER"
fi

origem="$(contagens "$POSTGRES_CONTAINER")"
restaurado="$(contagens "$RESTORE_CONTAINER")"
[ -n "$origem" ] || { echo "banco de origem sem tabelas" >&2; exit 1; }

divergiu=0
while IFS='=' read -r tabela n_origem; do
  n_rest="$(printf '%s\n' "$restaurado" | sed -n "s/^${tabela}=//p")"
  echo "tabela $tabela: origem=$n_origem restaurado=${n_rest:-ausente}"
  [ "$n_origem" = "${n_rest:-}" ] || divergiu=1
done <<< "$origem"

# Sentido inverso: tabela que existe só no banco restaurado também é divergência
while IFS='=' read -r tabela n_rest; do
  if ! printf '%s
' "$origem" | grep -q "^${tabela}="; then
    echo "tabela $tabela: só existe no restaurado (restaurado=$n_rest)"
    divergiu=1
  fi
done <<< "$restaurado"

if [ "$divergiu" -ne 0 ]; then
  echo "DIVERGÊNCIA entre origem e restauração" >&2
  exit 1
fi
echo "restore check ok"
