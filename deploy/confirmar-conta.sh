#!/usr/bin/env bash
# Confirma na mão uma conta ainda não confirmada (spec V11), para quando o SMTP falhar.
# Roda na VPS: docker exec no container do Postgres, com usuário e banco do próprio container.
# Uso: deploy/confirmar-conta.sh <email>
# Saída 0: conta confirmada agora ou já confirmada antes. Saída != 0: conta não existe ou erro.
set -euo pipefail

if [ "$#" -ne 1 ] || [ -z "$1" ]; then
  echo "uso: $0 <email>" >&2
  exit 2
fi

CONTAINER="${PORG_POSTGRES_CONTAINER:-porg-postgres}"

# O e-mail vai como variável do psql (:'email'), nunca interpolado no SQL.
# A busca usa lower(email), igual ao índice app_users_email_lower_uk.
# Só imprime o resultado: nada de hash, token ou linha da tabela.
resultado="$(docker exec -i -e PORG_EMAIL="$1" "$CONTAINER" \
  sh -c 'psql -v ON_ERROR_STOP=1 -X -q -tA -U "$POSTGRES_USER" -d "$POSTGRES_DB" -v email="$PORG_EMAIL"' <<'SQL' | tr -d '\r'
with alvo as (
    select id, email_confirmed_at from app_users where lower(email) = lower(:'email')
), confirmada as (
    update app_users u
       set email_confirmed_at = now(), updated_at = now()
      from alvo
     where u.id = alvo.id and u.email_confirmed_at is null
 returning u.id
)
select case
         when not exists (select 1 from alvo) then 'inexistente'
         when exists (select 1 from confirmada) then 'confirmada'
         else 'ja_confirmada'
       end;
SQL
)"

case "$resultado" in
  confirmada)
    echo "conta confirmada"
    ;;
  ja_confirmada)
    echo "conta já estava confirmada; nada mudou"
    ;;
  inexistente)
    echo "nenhuma conta com esse e-mail" >&2
    exit 1
    ;;
  *)
    echo "resposta inesperada do banco" >&2
    exit 3
    ;;
esac
