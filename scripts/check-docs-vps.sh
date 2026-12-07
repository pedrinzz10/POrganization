#!/usr/bin/env bash
# Spec V11 (T4 / CA4): validações de docs/deploy-vps.md.
# A spec V12 acrescentará checagens adicionais neste mesmo script.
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

if [ "$failures" -gt 0 ]; then
  echo "$failures verificação(ões) da V11 falharam"
  exit 1
fi
echo "docs/deploy-vps.md OK (V11)"
