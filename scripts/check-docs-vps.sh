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
