#!/usr/bin/env bash
# Spec V10: testes de backup do banco (T1), restore check (T2), unidades systemd (T3)
# e guia de segurança/deploy da VPS (T4).
#
# Contrato esperado dos scripts sob teste (variáveis de ambiente exportadas):
#   - RESTIC_REPOSITORY, RESTIC_PASSWORD
#   - BACKUP_DIR (pasta local de dumps; padrão em produção: /var/backups/porganization)
#   - POSTGRES_CONTAINER (padrão: porg-postgres), POSTGRES_USER (postgres), POSTGRES_DB (postgres)
#   - BEFORE_COMPARE_HOOK (opcional em porg-restore-check.sh: script executado após o
#     pg_restore e antes da comparação de contagens, recebendo o nome do container
#     restaurado em $1; usado em T2 para simular divergência no banco restaurado)
#
# Uso: bash scripts/test-backup.sh
set -euo pipefail

ROOT="$(git rev-parse --show-toplevel)"
BACKUP_SCRIPT="$ROOT/deploy/backup/porg-backup.sh"
RESTORE_CHECK_SCRIPT="$ROOT/deploy/backup/porg-restore-check.sh"
TIMER_FILE="$ROOT/deploy/backup/porg-backup.timer"
SERVICE_FILE="$ROOT/deploy/backup/porg-backup.service"
DOC_FILE="$ROOT/docs/deploy-vps.md"

CONTAINER="porg-postgres"
TEST_LABEL="porganization.test=v10-backup"
TMP="$(mktemp -d)"
created_container=false
failures=0

cleanup() {
  if [ "$created_container" = true ]; then
    docker rm -f "$CONTAINER" >/dev/null 2>&1 || true
  fi
  rm -rf "$TMP"
}
trap cleanup EXIT

ok() { echo "ok: $1"; }
fail() { echo "FALHA: $1"; failures=$((failures + 1)); }

mkdir -p "$TMP/restic-repo" "$TMP/local-backups" "$TMP/tmp" "$TMP/bin" "$TMP/home"
export TMPDIR="$TMP/tmp"

# Se restic não estiver instalado localmente, usa um shim via Docker (restic/restic:latest)
# montando $TMP no mesmo caminho POSIX dentro do container para preservar caminhos de repo e dumps.
if ! command -v restic >/dev/null 2>&1; then
  HOST_TMP="$TMP"
  USER_ARGS=(--user "$(id -u):$(id -g)")
  if command -v cygpath >/dev/null 2>&1; then
    HOST_TMP="$(cygpath -m "$TMP")"
    USER_ARGS=()
  fi
  cat > "$TMP/bin/restic" <<WRAPPER
#!/usr/bin/env bash
set -euo pipefail
workdir="/tmp"
case "\$PWD" in
  "$TMP" | "$TMP"/*) workdir="\$PWD" ;;
esac
stdin_flag=()
for arg in "\$@"; do
  if [ "\$arg" = "--stdin" ]; then
    stdin_flag=(-i)
    break
  fi
done
MSYS_NO_PATHCONV=1 exec docker run --rm "\${stdin_flag[@]}" ${USER_ARGS[*]:-} \\
  -v "$HOST_TMP:$TMP" \\
  -w "\$workdir" \\
  -e HOME="$TMP/home" \\
  -e RESTIC_CACHE_DIR="$TMP/home/.cache/restic" \\
  -e RESTIC_REPOSITORY \\
  -e RESTIC_PASSWORD \\
  restic/restic:latest "\$@"
WRAPPER
  chmod +x "$TMP/bin/restic"
  export PATH="$TMP/bin:$PATH"
fi

wait_postgres() {
  local name="$1"
  for _ in $(seq 1 30); do
    if docker exec "$name" pg_isready -U postgres -d postgres >/dev/null 2>&1; then
      return 0
    fi
    sleep 1
  done
  return 1
}

count_snapshots() {
  local json count
  json="$(restic snapshots --json)"
  count="$(printf '%s\n' "$json" | { grep -o '"short_id"' || true; } | wc -l | tr -d ' ')"
  printf '%s\n' "$count"
}

echo "== setup: postgres:17 descartável ($CONTAINER) e repositório restic local"
if docker ps -a --format '{{.Names}}' | grep -qx "$CONTAINER"; then
  if [ "$(docker inspect -f '{{index .Config.Labels "porganization.test"}}' "$CONTAINER" 2>/dev/null || true)" = "v10-backup" ]; then
    docker rm -f "$CONTAINER" >/dev/null
  else
    echo "ERRO DE SETUP: já existe um container '$CONTAINER' que não é de teste; pare ou remova antes de rodar." >&2
    exit 1
  fi
fi

DB_PASS="$(head -c 18 /dev/urandom | base64 | tr -dc 'A-Za-z0-9')"
RESTIC_PASS="$(head -c 18 /dev/urandom | base64 | tr -dc 'A-Za-z0-9')"

export RESTIC_REPOSITORY="$TMP/restic-repo"
export RESTIC_PASSWORD="$RESTIC_PASS"
export BACKUP_DIR="$TMP/local-backups"
export POSTGRES_CONTAINER="$CONTAINER"
export POSTGRES_USER="postgres"
export POSTGRES_DB="postgres"

docker run -d --name "$CONTAINER" \
  --label "$TEST_LABEL" \
  -e POSTGRES_USER=postgres \
  -e POSTGRES_DB=postgres \
  -e POSTGRES_PASSWORD="$DB_PASS" \
  postgres:17 >/dev/null
created_container=true

if ! wait_postgres "$CONTAINER"; then
  echo "ERRO DE SETUP: $CONTAINER não ficou pronto em 30s" >&2
  exit 1
fi

docker exec -i "$CONTAINER" psql -v ON_ERROR_STOP=1 -U postgres -d postgres >/dev/null <<'SQL'
CREATE TABLE v10_itens (
  id SERIAL PRIMARY KEY,
  nome TEXT NOT NULL
);
INSERT INTO v10_itens (nome) VALUES ('alpha'), ('beta'), ('gamma');

CREATE TABLE v10_registros (
  id SERIAL PRIMARY KEY,
  valor INT NOT NULL
);
INSERT INTO v10_registros (valor) VALUES (10), (20), (30), (40), (50);
SQL

restic init >/dev/null
ok "setup: $CONTAINER com 2 tabelas (v10_itens=3, v10_registros=5) e repo restic pronto"

# ---------- T1 (CA1): porg-backup.sh ----------
echo "== T1 (CA1): porg-backup.sh"
if [ ! -f "$BACKUP_SCRIPT" ]; then
  fail "T1 (CA1): $BACKUP_SCRIPT não encontrado"
else
  if grep -qE '^[[:space:]]*set[[:space:]]+-euo[[:space:]]+pipefail' "$BACKUP_SCRIPT"; then
    ok "T1 (CA1): porg-backup.sh usa set -euo pipefail"
  else
    fail "T1 (CA1): porg-backup.sh precisa usar set -euo pipefail"
  fi

  if grep -qw 'pg_dump' "$BACKUP_SCRIPT" \
    && grep -qE '(^|[[:space:]])(-Fc|-F[[:space:]]*c|--format[= ]custom)([[:space:]]|$)' "$BACKUP_SCRIPT"; then
    ok "T1 (CA1): porg-backup.sh usa pg_dump -Fc"
  else
    fail "T1 (CA1): porg-backup.sh precisa gerar dump com pg_dump -Fc"
  fi

  if grep -qE -- '--keep-daily[= ]+7' "$BACKUP_SCRIPT" \
    && grep -qE -- '--keep-weekly[= ]+4' "$BACKUP_SCRIPT" \
    && grep -qE -- '--keep-monthly[= ]+6' "$BACKUP_SCRIPT" \
    && grep -qE 'restic[[:space:]]+forget' "$BACKUP_SCRIPT" \
    && grep -qE -- '--prune' "$BACKUP_SCRIPT"; then
    ok "T1 (CA1): porg-backup.sh configura retenção restic (7 diários, 4 semanais, 6 mensais com --prune)"
  else
    fail "T1 (CA1): porg-backup.sh precisa aplicar retenção restic (7 diários, 4 semanais, 6 mensais com --prune)"
  fi

  if grep -qw 'find' "$BACKUP_SCRIPT" && grep -qE -- '-mtime[[:space:]]+\+?[12]' "$BACKUP_SCRIPT"; then
    ok "T1 (CA1): porg-backup.sh limpa cópias locais com mais de 2 dias"
  else
    fail "T1 (CA1): porg-backup.sh precisa limitar cópia local a 2 dias (find ... -mtime)"
  fi

  code=0
  out="$(bash "$BACKUP_SCRIPT" 2>&1)" || code=$?
  if [ "$code" -ne 0 ]; then
    fail "T1 (CA1): porg-backup.sh falhou com container ativo (exit $code): $out"
  else
    snaps="$(count_snapshots)"
    if [ "$snaps" = "1" ]; then
      ok "T1 (CA1): backup com container ativo criou 1 snapshot"
    else
      fail "T1 (CA1): esperado 1 snapshot após backup, encontrado $snaps"
    fi
  fi

  docker stop "$CONTAINER" >/dev/null
  code=0
  out="$(bash "$BACKUP_SCRIPT" 2>&1)" || code=$?
  snaps_after_fail="$(count_snapshots)"
  if [ "$code" -eq 0 ]; then
    fail "T1 (CA1): porg-backup.sh deveria falhar com $CONTAINER parado (saiu 0)"
  else
    ok "T1 (CA1): porg-backup.sh falhou com $CONTAINER parado (exit $code)"
  fi

  if [ "$snaps_after_fail" = "1" ]; then
    ok "T1 (CA1): falha do pg_dump não criou snapshot vazio (continua 1 snapshot)"
  else
    fail "T1 (CA1): após falha do pg_dump esperava 1 snapshot, encontrado $snaps_after_fail"
  fi

  docker start "$CONTAINER" >/dev/null
  if ! wait_postgres "$CONTAINER"; then
    echo "ERRO DE SETUP: $CONTAINER não voltou após docker start" >&2
    exit 1
  fi
fi

# ---------- T2 (CA2): porg-restore-check.sh ----------
echo "== T2 (CA2): porg-restore-check.sh"
if [ ! -f "$RESTORE_CHECK_SCRIPT" ]; then
  fail "T2 (CA2): $RESTORE_CHECK_SCRIPT não encontrado"
else
  snaps_now="$(count_snapshots)"
  if [ "$snaps_now" -lt 1 ]; then
    fail "T2 (CA2): nenhum snapshot no repositório restic para testar o restore"
  else
    code=0
    out="$(bash "$RESTORE_CHECK_SCRIPT" 2>&1)" || code=$?
    if [ "$code" -ne 0 ]; then
      fail "T2 (CA2): porg-restore-check.sh deveria sair 0 com contagens iguais (exit $code): $out"
    else
      if printf '%s\n' "$out" | grep -qE 'v10_itens[^0-9]+3([^0-9]|$)' \
        && printf '%s\n' "$out" | grep -qE 'v10_registros[^0-9]+5([^0-9]|$)'; then
        ok "T2 (CA2): porg-restore-check.sh saiu 0 e imprimiu contagens iguais (v10_itens=3, v10_registros=5)"
      else
        fail "T2 (CA2): porg-restore-check.sh saiu 0 mas não imprimiu as contagens das tabelas (v10_itens=3 e v10_registros=5): $out"
      fi
    fi

    HOOK_MARKER="$TMP/hook-ran"
    HOOK_SCRIPT="$TMP/delete-rows-in-restored.sh"
    cat > "$HOOK_SCRIPT" <<EOF
#!/usr/bin/env bash
set -euo pipefail
restored_container="\$1"
touch "$HOOK_MARKER"
docker exec "\$restored_container" psql -v ON_ERROR_STOP=1 -U postgres -d postgres \
  -c "DELETE FROM v10_itens WHERE id = 1;" >/dev/null
EOF
    chmod +x "$HOOK_SCRIPT"

    code=0
    out="$(BEFORE_COMPARE_HOOK="$HOOK_SCRIPT" bash "$RESTORE_CHECK_SCRIPT" 2>&1)" || code=$?
    if [ ! -f "$HOOK_MARKER" ]; then
      fail "T2 (CA2): BEFORE_COMPARE_HOOK não foi executado pelo porg-restore-check.sh (exit $code): $out"
    elif [ "$code" -eq 0 ]; then
      fail "T2 (CA2): porg-restore-check.sh deveria falhar após apagar linha no container restaurado (saiu 0)"
    else
      ok "T2 (CA2): porg-restore-check.sh detectou divergência após apagar linha no container restaurado (exit $code)"
    fi
  fi
fi

# ---------- T3 (CA3): unidades systemd ----------
echo "== T3 (CA3): unidades systemd (porg-backup.timer e porg-backup.service)"
if [ ! -f "$TIMER_FILE" ]; then
  fail "T3 (CA3): $TIMER_FILE não encontrado"
else
  if grep -qE '^[[:space:]]*OnCalendar=\*-\*-\* 03:30:00[[:space:]]*$' "$TIMER_FILE"; then
    ok "T3 (CA3): timer tem OnCalendar=*-*-* 03:30:00"
  else
    fail "T3 (CA3): timer precisa conter OnCalendar=*-*-* 03:30:00"
  fi

  if grep -qE '^[[:space:]]*Persistent=true[[:space:]]*$' "$TIMER_FILE"; then
    ok "T3 (CA3): timer tem Persistent=true"
  else
    fail "T3 (CA3): timer precisa conter Persistent=true"
  fi

  if grep -qE '^\[Unit\]' "$TIMER_FILE" && grep -qE '^\[Timer\]' "$TIMER_FILE" && grep -qE '^\[Install\]' "$TIMER_FILE"; then
    ok "T3 (CA3): timer tem seções [Unit], [Timer] e [Install]"
  else
    fail "T3 (CA3): timer precisa conter as seções [Unit], [Timer] e [Install]"
  fi
fi

if [ ! -f "$SERVICE_FILE" ]; then
  fail "T3 (CA3): $SERVICE_FILE não encontrado"
else
  if grep -qE '^[[:space:]]*Type=oneshot[[:space:]]*$' "$SERVICE_FILE"; then
    ok "T3 (CA3): service tem Type=oneshot"
  else
    fail "T3 (CA3): service precisa conter Type=oneshot"
  fi

  if grep -qE '^[[:space:]]*EnvironmentFile=/etc/porganization/backup\.env[[:space:]]*$' "$SERVICE_FILE"; then
    ok "T3 (CA3): service tem EnvironmentFile=/etc/porganization/backup.env"
  else
    fail "T3 (CA3): service precisa conter EnvironmentFile=/etc/porganization/backup.env"
  fi

  if grep -qE '^[[:space:]]*ExecStart=.*porg-backup\.sh' "$SERVICE_FILE"; then
    ok "T3 (CA3): service tem ExecStart chamando porg-backup.sh"
  else
    fail "T3 (CA3): service precisa ter ExecStart apontando para porg-backup.sh"
  fi
fi

if [ -f "$TIMER_FILE" ] && [ -f "$SERVICE_FILE" ]; then
  if command -v systemd-analyze >/dev/null 2>&1; then
    mkdir -p "$TMP/systemd"
    cp "$TIMER_FILE" "$TMP/systemd/porg-backup.timer"
    # Substitui apenas ExecStart na cópia para validar diretivas mesmo sem o script instalado no caminho da VPS.
    sed -E 's|^[[:space:]]*ExecStart=.*|ExecStart=/bin/true|' "$SERVICE_FILE" > "$TMP/systemd/porg-backup.service"
    code=0
    out="$(systemd-analyze verify --man=no "$TMP/systemd/porg-backup.service" "$TMP/systemd/porg-backup.timer" 2>&1)" || code=$?
    if [ "$code" -eq 0 ]; then
      ok "T3 (CA3): systemd-analyze verify passou"
    elif printf '%s\n' "$out" | grep -qE 'porg-backup\.(service|timer):'; then
      fail "T3 (CA3): systemd-analyze verify encontrou erro nas unidades: $out"
    else
      ok "T3 (CA3): systemd-analyze verify sem erros nas unidades (validado também via grep)"
    fi
  else
    ok "T3 (CA3): systemd-analyze indisponível neste ambiente; validado via grep"
  fi
fi

# ---------- T4 (CA4): docs/deploy-vps.md ----------
echo "== T4 (CA4): docs/deploy-vps.md"
if [ ! -f "$DOC_FILE" ]; then
  fail "T4 (CA4): $DOC_FILE não encontrado"
else
  for section in SSH Firewall fail2ban Swap Traefik Backup Segredos; do
    if grep -qiE "^#+[[:space:]].*${section}" "$DOC_FILE"; then
      ok "T4 (CA4): seção '$section' presente"
    else
      fail "T4 (CA4): docs/deploy-vps.md precisa conter seção '$section'"
    fi
  done

  if grep -qiw 'deploy' "$DOC_FILE" \
    && grep -qiE 'PasswordAuthentication|sem senha' "$DOC_FILE" \
    && grep -qiE 'PermitRootLogin|sem root' "$DOC_FILE"; then
    ok "T4 (CA4): cobre usuário deploy e SSH sem senha/root"
  else
    fail "T4 (CA4): docs/deploy-vps.md precisa cobrir usuário deploy e SSH sem senha e sem root"
  fi

  if grep -qiw 'ufw' "$DOC_FILE" \
    && grep -qi 'hPanel' "$DOC_FILE" \
    && grep -qw '22' "$DOC_FILE" \
    && grep -qw '80' "$DOC_FILE" \
    && grep -qw '443' "$DOC_FILE"; then
    ok "T4 (CA4): cobre ufw, Firewall do hPanel e portas 22, 80 e 443"
  else
    fail "T4 (CA4): docs/deploy-vps.md precisa cobrir ufw, hPanel e portas 22, 80 e 443"
  fi

  if grep -qi 'fail2ban' "$DOC_FILE" && grep -qi 'systemd' "$DOC_FILE"; then
    ok "T4 (CA4): cobre fail2ban com backend systemd"
  else
    fail "T4 (CA4): docs/deploy-vps.md precisa cobrir fail2ban com backend systemd"
  fi

  if grep -qiE '2[[:space:]]*GB|2G|2048' "$DOC_FILE" \
    && grep -qi 'unattended-upgrades' "$DOC_FILE" \
    && grep -qi 'reboot' "$DOC_FILE"; then
    ok "T4 (CA4): cobre swap de 2 GB e unattended-upgrades sem reboot automático"
  else
    fail "T4 (CA4): docs/deploy-vps.md precisa cobrir swap de 2 GB e unattended-upgrades sem reboot automático"
  fi

  if grep -qi 'docker inspect' "$DOC_FILE" && grep -qiw 'R2' "$DOC_FILE"; then
    ok "T4 (CA4): cobre docker inspect do Traefik e Cloudflare R2"
  else
    fail "T4 (CA4): docs/deploy-vps.md precisa cobrir docker inspect (Traefik) e bucket Cloudflare R2"
  fi

  if grep -qi 'pdv-backend' "$DOC_FILE" \
    && grep -qi 'traefik' "$DOC_FILE" \
    && grep -qiE '(não|nao|nunca|sem|evite)[[:space:]]+(reinici|edit|alter|mex)' "$DOC_FILE"; then
    ok "T4 (CA4): contém aviso explícito sobre não reiniciar/editar Traefik e pdv-backend"
  else
    fail "T4 (CA4): docs/deploy-vps.md precisa dizer explicitamente para não reiniciar nem editar o compose do Traefik nem o do pdv-backend"
  fi
fi

if [ "$failures" -gt 0 ]; then
  echo "$failures teste(s) da V10 falharam"
  exit 1
fi
echo "todos os testes da V10 passaram"
