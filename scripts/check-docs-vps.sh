#!/usr/bin/env bash
# Spec V11 (T4 / CA4): validações de docs/deploy-vps.md.
# Spec V12 (CA2 e T3 / CA3): limpeza do Render/cron externo, docs/virada-vps.md e docs/arquitetura.md.
# Uso: bash scripts/check-docs-vps.sh
set -euo pipefail

ROOT="$(git rev-parse --show-toplevel)"
DOC_VPS="$ROOT/docs/deploy-vps.md"

failures=0
ok() { echo "ok: $1"; }
fail() { echo "FALHA: $1"; failures=$((failures + 1)); }

echo "== V11 T4 (CA4): docs/deploy-vps.md"
if [ ! -f "$DOC_VPS" ]; then
  fail "T4 (CA4): docs/deploy-vps.md não existe"
else
  if grep -qiE '^#+[[:space:]].*Primeira subida' "$DOC_VPS"; then
    ok "T4 (CA4): docs/deploy-vps.md contém a seção 'Primeira subida'"

    # Extrai o conteúdo da seção 'Primeira subida' até a próxima seção de mesmo nível ou superior.
    section_text="$(awk '
      BEGIN { in_sec = 0; level = 0 }
      /^#+[[:space:]]/ {
        match($0, /^#+/)
        cur = RLENGTH
        if (in_sec && cur <= level) {
          in_sec = 0
        }
        if (!in_sec && tolower($0) ~ /primeira subida/) {
          in_sec = 1
          level = cur
        }
      }
      in_sec { print }
    ' "$DOC_VPS")"

    if printf '%s\n' "$section_text" | grep -qw 'AUTH_JWT_PRIVATE_KEY'; then
      ok "T4 (CA4): seção 'Primeira subida' cita AUTH_JWT_PRIVATE_KEY"
    else
      fail "T4 (CA4): seção 'Primeira subida' precisa citar AUTH_JWT_PRIVATE_KEY"
    fi

    if printf '%s\n' "$section_text" | grep -qF '.env'; then
      ok "T4 (CA4): seção 'Primeira subida' cita o .env"
    else
      fail "T4 (CA4): seção 'Primeira subida' precisa cobrir o preenchimento do .env"
    fi

    if printf '%s\n' "$section_text" | grep -qiE 'docker[[:space:]]+compose'; then
      ok "T4 (CA4): seção 'Primeira subida' explica como subir com docker compose"
    else
      fail "T4 (CA4): seção 'Primeira subida' precisa explicar como subir o stack com docker compose"
    fi

    if printf '%s\n' "$section_text" | grep -qF 'confirmar-conta.sh'; then
      ok "T4 (CA4): seção 'Primeira subida' cita confirmar-conta.sh"
    else
      fail "T4 (CA4): seção 'Primeira subida' precisa citar confirmar-conta.sh"
    fi

    # Junta linhas continuadas com barra invertida (\) para aceitar comandos quebrados.
    section_joined="$(printf '%s\n' "$section_text" | awk '
      {
        sub(/\r$/, "")
        if (sub(/[[:space:]]*\\[[:space:]]*$/, "")) {
          buf = buf $0 " "
        } else {
          print buf $0
          buf = ""
        }
      }
      END { if (buf != "") print buf }
    ')"

    if printf '%s\n' "$section_joined" | grep -qE '(^|[[:space:]`])scp[[:space:]].*deploy/confirmar-conta\.sh'; then
      ok "T4 (CA4): seção 'Primeira subida' tem scp copiando deploy/confirmar-conta.sh"
    else
      fail "T4 (CA4): seção 'Primeira subida' precisa ter comando scp copiando deploy/confirmar-conta.sh para a VPS"
    fi

    if printf '%s\n' "$section_joined" | awk '
      BEGIN { in_code = 0; block_opt = 0; block_confirm = 0; found = 0 }
      /^[[:space:]]*```/ {
        in_code = !in_code
        block_opt = 0
        block_confirm = 0
        next
      }
      /(^|[[:space:]`])scp[[:space:]]/ { next }
      {
        has_opt = ($0 ~ /\/opt\/porganization/)
        has_confirm = ($0 ~ /confirmar-conta\.sh/ && $0 !~ /deploy\/confirmar-conta\.sh/)
        if (has_opt && has_confirm) {
          found = 1
        }
        if (in_code) {
          if (has_opt) block_opt = 1
          if (has_confirm) block_confirm = 1
          if (block_opt && block_confirm) found = 1
        }
      }
      END { exit(found ? 0 : 1) }
    '; then
      ok "T4 (CA4): seção 'Primeira subida' executa confirmar-conta.sh a partir de /opt/porganization"
    else
      fail "T4 (CA4): seção 'Primeira subida' precisa mostrar a execução de confirmar-conta.sh junto de /opt/porganization"
    fi

    if printf '%s\n' "$section_joined" | grep -qE 'docker[[:space:]]+login[[:space:]]+ghcr\.io'; then
      ok "T4 (CA4): seção 'Primeira subida' inclui docker login ghcr.io"
    else
      fail "T4 (CA4): seção 'Primeira subida' precisa incluir docker login ghcr.io antes do pull"
    fi

    if printf '%s\n' "$section_text" | grep -qiE 'MAIL_USERNAME.*obrigat|obrigat.*MAIL_USERNAME'; then
      ok "T4 (CA4): seção 'Primeira subida' avisa que MAIL_USERNAME é obrigatório"
    else
      fail "T4 (CA4): seção 'Primeira subida' precisa deixar claro na linha de MAIL_USERNAME que ele é obrigatório"
    fi

    if printf '%s\n' "$section_joined" | grep -qE 'docker[[:space:]]+compose[[:space:]]+logs[[:space:]]+([^[:space:]]+[[:space:]]+)*porg-api'; then
      ok "T4 (CA4): seção 'Primeira subida' orienta a conferir docker compose logs porg-api"
    else
      fail "T4 (CA4): seção 'Primeira subida' precisa orientar a conferir docker compose logs porg-api se o e-mail não chegar"
    fi
  else
    fail "T4 (CA4): docs/deploy-vps.md não contém a seção 'Primeira subida'"
  fi

  if grep -qF 'confirmar-conta.sh' "$DOC_VPS"; then
    ok "T4 (CA4): docs/deploy-vps.md cita confirmar-conta.sh"
  else
    fail "T4 (CA4): docs/deploy-vps.md precisa citar confirmar-conta.sh"
  fi

  if grep -qw 'AUTH_JWT_PRIVATE_KEY' "$DOC_VPS"; then
    ok "T4 (CA4): docs/deploy-vps.md cita AUTH_JWT_PRIVATE_KEY"
  else
    fail "T4 (CA4): docs/deploy-vps.md precisa citar AUTH_JWT_PRIVATE_KEY"
  fi

  if ! grep -qi 'export-supabase' "$DOC_VPS"; then
    ok "T4 (CA4): docs/deploy-vps.md não contém export-supabase"
  else
    fail "T4 (CA4): docs/deploy-vps.md não pode conter export-supabase"
  fi

  if ! grep -qi 'import-vps' "$DOC_VPS"; then
    ok "T4 (CA4): docs/deploy-vps.md não contém import-vps"
  else
    fail "T4 (CA4): docs/deploy-vps.md não pode conter import-vps"
  fi
fi

echo "== V12 CA2: limpeza do Render e do cron externo"
if [ ! -e "$ROOT/render.yaml" ]; then
  ok "V12 CA2: render.yaml não existe"
else
  fail "V12 CA2: render.yaml ainda existe"
fi

ENV_PROD="$ROOT/frontend/src/environments/environment.ts"
if [ ! -f "$ENV_PROD" ]; then
  fail "V12 CA2: frontend/src/environments/environment.ts não existe"
elif grep -qF 'https://porg-api.lynxpdv.cloud/api' "$ENV_PROD"; then
  ok "V12 CA2: environment.ts contém https://porg-api.lynxpdv.cloud/api"
else
  fail "V12 CA2: environment.ts precisa conter https://porg-api.lynxpdv.cloud/api"
fi

for term in CRON_SECRET X-Cron-Secret InternalCronController render.yaml onrender.com; do
  matches="$(git -C "$ROOT" grep -nF "$term" -- . ':!PLANO_IMPLEMENTACAO.md' ':!specs.json' ':!scripts/check-docs-vps.sh' || true)"
  if [ -z "$matches" ]; then
    ok "V12 CA2: nenhuma referência a '$term' fora de PLANO_IMPLEMENTACAO.md, specs.json e check-docs-vps.sh"
  else
    refs="$(printf '%s\n' "$matches" | cut -d: -f1,2 | tr '\n' ' ' | sed 's/[[:space:]]*$//')"
    fail "V12 CA2: '$term' ainda aparece em: $refs"
  fi
done

echo "== V12 T3 (CA3): docs/virada-vps.md e docs/arquitetura.md"
DOC_VIRADA="$ROOT/docs/virada-vps.md"
if [ ! -f "$DOC_VIRADA" ]; then
  fail "V12 T3 (CA3): docs/virada-vps.md não existe"
else
  ok "V12 T3 (CA3): docs/virada-vps.md existe"

  if grep -qE '(^|[^A-Za-z0-9_])T-5([^A-Za-z0-9_]|$)' "$DOC_VIRADA"; then
    ok "V12 T3 (CA3): docs/virada-vps.md contém a marca T-5"
  else
    fail "V12 T3 (CA3): docs/virada-vps.md precisa conter a marca T-5"
  fi

  if grep -qE '(^|[^A-Za-z0-9_])T0([^A-Za-z0-9_]|$)' "$DOC_VIRADA"; then
    ok "V12 T3 (CA3): docs/virada-vps.md contém a marca T0"
  else
    fail "V12 T3 (CA3): docs/virada-vps.md precisa conter a marca T0"
  fi

  if grep -qiE '^#+[[:space:]].*voltar[[:space:]]+atr(á|Á)s' "$DOC_VIRADA"; then
    ok "V12 T3 (CA3): docs/virada-vps.md contém a seção 'Voltar atrás'"

    voltar_text="$(awk '
      BEGIN { in_sec = 0; level = 0; in_code = 0 }
      {
        line = $0
        sub(/\r$/, "", line)
        if (line ~ /^[[:space:]]*```/) {
          in_code = !in_code
          if (in_sec) print line
          next
        }
        if (!in_code && line ~ /^#+[[:space:]]/) {
          match(line, /^#+/)
          cur = RLENGTH
          if (in_sec && cur <= level) {
            in_sec = 0
          }
          low = tolower(line)
          if (!in_sec && low ~ /voltar[[:space:]]+atr(á|Á|a)s/) {
            in_sec = 1
            level = cur
          }
        }
        if (in_sec) print line
      }
    ' "$DOC_VIRADA")"

    if printf '%s\n' "$voltar_text" | grep -qE 'docker[[:space:]]+login[[:space:]]+ghcr\.io'; then
      ok "V12 T3 (CA3): seção 'Voltar atrás' de docs/virada-vps.md contém docker login ghcr.io"
    else
      fail "V12 T3 (CA3): seção 'Voltar atrás' de docs/virada-vps.md precisa conter docker login ghcr.io antes do deploy.sh"
    fi
  else
    fail "V12 T3 (CA3): docs/virada-vps.md precisa conter a seção 'Voltar atrás'"
  fi

  if ! grep -qE 'sudo[[:space:]]+systemctl[[:space:]]+start[[:space:]]+porg-backup' "$DOC_VIRADA"; then
    ok "V12 T3 (CA3): docs/virada-vps.md não contém sudo systemctl start porg-backup"
  else
    fail "V12 T3 (CA3): docs/virada-vps.md não deve conter sudo systemctl start porg-backup (deploy não tem senha de sudo)"
  fi

  if grep -qF 'scripts/build_specs.py' "$DOC_VIRADA"; then
    ok "V12 T3 (CA3): docs/virada-vps.md cita scripts/build_specs.py"
  else
    fail "V12 T3 (CA3): docs/virada-vps.md precisa citar scripts/build_specs.py"
  fi
fi

DOC_ARQ="$ROOT/docs/arquitetura.md"
if [ ! -f "$DOC_ARQ" ]; then
  fail "V12 T3 (CA3): docs/arquitetura.md não existe"
else
  # Remove qualquer seção (e subseções) cujo título contenha 'Histórico', preservando o número da linha original.
  arq_sem_historico="$(awk '
    BEGIN { in_hist = 0; hist_level = 0; in_code = 0 }
    {
      line = $0
      sub(/\r$/, "", line)
      if (line ~ /^[[:space:]]*```/) {
        in_code = !in_code
        if (!in_hist) print NR ":" line
        next
      }
      if (!in_code && line ~ /^#+[[:space:]]/) {
        match(line, /^#+/)
        cur = RLENGTH
        if (in_hist && cur <= hist_level) {
          in_hist = 0
          hist_level = 0
        }
        low = tolower(line)
        if (!in_hist && low ~ /hist(ó|Ó|o)rico/) {
          in_hist = 1
          hist_level = cur
        }
      }
      if (!in_hist) print NR ":" line
    }
  ' "$DOC_ARQ")"

  render_hits="$(printf '%s\n' "$arq_sem_historico" | grep -E '^[0-9]+:(.*[^A-Za-z0-9_])?Render([^A-Za-z0-9_]|$)' || true)"
  if [ -z "$render_hits" ]; then
    ok "V12 T3 (CA3): docs/arquitetura.md não contém 'Render' fora de seção 'Histórico'"
  else
    linhas="$(printf '%s\n' "$render_hits" | cut -d: -f1 | tr '\n' ' ' | sed 's/[[:space:]]*$//')"
    fail "V12 T3 (CA3): docs/arquitetura.md ainda contém 'Render' fora de seção 'Histórico' (linha(s): $linhas)"
  fi

  supabase_auth_hits="$(printf '%s\n' "$arq_sem_historico" | grep -iF 'Supabase Auth' || true)"
  if [ -z "$supabase_auth_hits" ]; then
    ok "V12 T3 (CA3): docs/arquitetura.md não contém 'Supabase Auth' fora de seção 'Histórico'"
  else
    linhas="$(printf '%s\n' "$supabase_auth_hits" | cut -d: -f1 | tr '\n' ' ' | sed 's/[[:space:]]*$//')"
    fail "V12 T3 (CA3): docs/arquitetura.md ainda contém 'Supabase Auth' fora de seção 'Histórico' (linha(s): $linhas)"
  fi
fi

if [ "$failures" -gt 0 ]; then
  echo "$failures verificação(ões) da VPS falharam"
  exit 1
fi
echo "checagens da VPS OK (V11 + V12)"
