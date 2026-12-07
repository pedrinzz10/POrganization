# Segurança

## Reportar uma vulnerabilidade

Não abra issue pública. Use o [aviso privado de vulnerabilidade do GitHub](https://github.com/pedrinzz10/POrganization/security/advisories/new) deste repositório.

## Segredos

O repositório é público. Nenhum segredo entra no git: ele guarda só os **nomes** das variáveis (no `.env.example`), e os valores ficam em cada ambiente.

| Ambiente | Onde ficam os valores |
|---|---|
| Local | `.env` na raiz (ignorado pelo git), criado por `bash scripts/setup-dev.sh` |
| Testes e CI | não usam segredos: banco no Testcontainers e chave de teste gerada para os JWT |
| API (VPS) | `/opt/porganization/.env` na VPS (dono `deploy`, `chmod 600`), a partir do `deploy/.env.example`; veja `docs/deploy-vps.md` |
| Deploy (GitHub Actions) | secrets `VPS_HOST`, `VPS_USER` e `VPS_SSH_KEY` do repositório |
| Frontend (Vercel) | só valores públicos: a URL da API |

A API assina os próprios tokens de login com a chave privada EC P-256 do `AUTH_JWT_PRIVATE_KEY` (ES256) e guarda as senhas com bcrypt; os refresh tokens ficam no banco só como hash.

### Camadas de proteção

1. **`.gitignore`**: ignora `.env`, chaves e certificados. Coberto por `scripts/check-structure.sh`.
2. **Hook pre-commit** (`.githooks/pre-commit`): roda `scripts/check-secrets.sh` no conteúdo staged e o gitleaks, se instalado. Ative com `bash scripts/setup-dev.sh`.
3. **CI** (`.github/workflows/secrets.yml`): check `segredos` em todo push e PR, com `check-secrets`, os testes dele e o gitleaks no histórico inteiro.
4. **GitHub**: secret scanning e push protection ativos; a `main` só recebe mudanças por PR, sem force push. Confira com `bash scripts/check-github-security.sh`.

Falso positivo no `check-secrets`? Troque o valor literal por uma variável (`${VAR}`) ou monte o texto em tempo de execução, como em `scripts/test-check-secrets.sh`.

## Se um segredo vazar

Apagar o arquivo ou reescrever o histórico **não resolve**: o valor pode já ter sido copiado. A ordem é:

1. **Revogar e trocar o segredo na origem, imediatamente.**
   - Senha do banco: `ALTER USER` no `porg-postgres` da VPS e o novo valor em `DB_PASSWORD`.
   - Chave de assinatura JWT (`AUTH_JWT_PRIVATE_KEY`): gerar outra (como no `.env.example`); todos os tokens emitidos antes deixam de valer.
   - Chave SSH do deploy (`VPS_SSH_KEY`): tirar a pública do `authorized_keys` do `deploy` na VPS e cadastrar um par novo.
   - Outros (SMTP, Google OAuth, VAPID, `GOOGLE_TOKEN_KEY`, chaves do R2 e senha do restic): gerar novo valor no provedor.
2. Atualizar o novo valor no `.env` local e no `/opt/porganization/.env` da VPS (e recriar a API com `docker compose up -d porg-api`).
3. Remover o valor do código, com um commit normal.
4. Verificar nos logs do serviço se houve acesso indevido no período.
5. Se o alerta veio do secret scanning do GitHub, fechá-lo como *revoked*.
