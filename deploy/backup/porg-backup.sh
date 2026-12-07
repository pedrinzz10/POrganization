#!/usr/bin/env bash
# Backup diário do banco do POrganization: pg_dump -Fc + restic (fora da VPS).
# Variáveis (vêm de /etc/porganization/backup.env): RESTIC_REPOSITORY, RESTIC_PASSWORD,
# e opcionais BACKUP_DIR, POSTGRES_CONTAINER, POSTGRES_USER, POSTGRES_DB.
# Sem POSTGRES_USER/POSTGRES_DB, o pg_dump usa os do próprio container (expandidos dentro dele),
# como o deploy/confirmar-conta.sh; definidos no ambiente, eles valem no lugar.
set -euo pipefail
umask 077

BACKUP_DIR="${BACKUP_DIR:-/var/backups/porganization}"
POSTGRES_CONTAINER="${POSTGRES_CONTAINER:-porg-postgres}"
# Só passa para o container o que foi definido aqui; o resto vem do ambiente do container
PG_ENV=()
[ -n "${POSTGRES_USER:-}" ] && PG_ENV+=(-e "POSTGRES_USER=$POSTGRES_USER")
[ -n "${POSTGRES_DB:-}" ] && PG_ENV+=(-e "POSTGRES_DB=$POSTGRES_DB")
: "${RESTIC_REPOSITORY:?RESTIC_REPOSITORY não definido}"
: "${RESTIC_PASSWORD:?RESTIC_PASSWORD não definido}"
export RESTIC_REPOSITORY RESTIC_PASSWORD

mkdir -p "$BACKUP_DIR"
chmod 700 "$BACKUP_DIR"
stamp="$(date +%Y%m%d-%H%M%S)"
dump="$BACKUP_DIR/porg-$stamp.dump"
parcial="$dump.parcial"
trap 'rm -f "$parcial"' EXIT

echo "gerando dump do banco de $POSTGRES_CONTAINER"
docker exec ${PG_ENV[@]+"${PG_ENV[@]}"} "$POSTGRES_CONTAINER"   sh -c 'pg_dump -U "${POSTGRES_USER:-postgres}" -d "${POSTGRES_DB:-${POSTGRES_USER:-postgres}}" -Fc' > "$parcial"
[ -s "$parcial" ] || { echo "dump vazio" >&2; exit 1; }
chmod 600 "$parcial"
mv "$parcial" "$dump"

echo "enviando snapshot para o restic"
restic backup --tag porganization "$dump"

echo "aplicando retenção (7 diários, 4 semanais, 6 mensais)"
restic forget --tag porganization --group-by tags --keep-daily 7 --keep-weekly 4 --keep-monthly 6 --prune

# Cópia local só dos últimos 2 dias
find "$BACKUP_DIR" -maxdepth 1 -name 'porg-*.dump' -mtime +2 -delete
echo "backup concluído: $dump"
