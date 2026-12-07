# Deploy na VPS: segurança e backup

VPS Hostinger KVM 1, Ubuntu 24.04, IP `<IP_DA_VPS>`, compartilhada com o Lynx PDV.
A API fica em `porg-api.lynxpdv.cloud` (registro DNS já criado).

> **Aviso: não reiniciar nem editar o compose do Traefik nem o do pdv-backend.**
> Eles atendem o Lynx PDV em produção. O POrganization só se conecta à rede do Traefik
> (por labels nos próprios containers) e nunca mexe nesses dois projetos.

Faça os passos na ordem. Sempre mantenha uma sessão SSH aberta ao alterar o SSH ou o firewall.

## 1. Usuário deploy e SSH

Antes de desligar o login por root, **confira como o deploy do Lynx PDV acessa a VPS**
(chave do GitHub Actions, scripts, `ssh root@...`). Se ele usa root, mantenha o root por
chave até migrá-lo, ou migre o Lynx primeiro. Não quebre o deploy do Lynx.

```bash
adduser --disabled-password --gecos "" deploy
usermod -aG docker,sudo deploy
install -d -m 700 -o deploy -g deploy /home/deploy/.ssh
# cole a chave pública em /home/deploy/.ssh/authorized_keys (chmod 600, dono deploy)
```

Teste `ssh deploy@<IP_DA_VPS>` em outra janela. Depois, em `/etc/ssh/sshd_config.d/00-porg.conf`:

```
PasswordAuthentication no
PermitRootLogin no
PubkeyAuthentication yes
```

Se o Lynx usa root, use `PermitRootLogin prohibit-password` no lugar de `no`.
O prefixo `00-` é de propósito: o sshd usa o primeiro valor lido, e o `50-cloud-init.conf` do Ubuntu
(que costuma ligar `PasswordAuthentication yes`) vence qualquer arquivo com prefixo maior.
Valide com `sshd -t`, recarregue com `systemctl reload ssh` e confira a configuração efetiva:

```bash
sshd -T | grep -E 'passwordauthentication|permitrootlogin'
```

## 2. Firewall

Duas camadas, liberando apenas **22, 80 e 443**:

1. **Firewall do hPanel** (Hostinger): regras de entrada TCP 22, 80 e 443; o resto descartado.
2. **ufw** na VPS:

```bash
ufw default deny incoming
ufw default allow outgoing
ufw allow 22/tcp
ufw allow 80/tcp
ufw allow 443/tcp
ufw enable
```

Atenção: portas publicadas pelo Docker passam por cima do ufw. Nunca publique a porta do
Postgres (`ports:`); use só a rede interna do compose.

## 3. fail2ban

```bash
apt install -y fail2ban
```

`/etc/fail2ban/jail.d/sshd.local`:

```
[sshd]
enabled = true
backend = systemd
maxretry = 5
bantime = 1h
```

`systemctl restart fail2ban` e confira com `fail2ban-client status sshd`.

## 4. Swap de 2 GB e atualizações

```bash
fallocate -l 2G /swapfile && chmod 600 /swapfile
mkswap /swapfile && swapon /swapfile
echo '/swapfile none swap sw 0 0' >> /etc/fstab
```

Atualizações automáticas de segurança, **sem reboot automático**:

```bash
apt install -y unattended-upgrades
dpkg-reconfigure -plow unattended-upgrades
```

Em `/etc/apt/apt.conf.d/50unattended-upgrades` deixe `Unattended-Upgrade::Automatic-Reboot "false";`.
Reinicie a VPS manualmente, em horário combinado, quando `/var/run/reboot-required` existir.

## 5. Traefik existente (somente leitura)

Descubra a rede e o certresolver **sem alterar nada**:

```bash
docker ps --format '{{.Names}}'
docker inspect <container-do-traefik> --format '{{json .NetworkSettings.Networks}}'
docker inspect <container-do-traefik> --format '{{json .Args}}'          # procure certificatesresolvers.<nome>
docker inspect pdv-backend --format '{{json .Config.Labels}}'            # veja como o Lynx declara rota e resolver
```

Use o nome da rede como rede externa (`external: true`) no compose do POrganization e o nome do
certresolver nas labels do container da API
(regra do roteador e resolver):

```
traefik.http.routers.porg-api.rule=Host(`porg-api.lynxpdv.cloud`) && PathPrefix(`/api`)
traefik.http.routers.porg-api.tls.certresolver=<nome>
```

Não reinicie nem edite o Traefik nem o pdv-backend para isso.

## 6. Backup do banco

Backup diário às 03:30, fora da VPS, com restic no Cloudflare R2.

1. Crie um bucket R2 (ex.: `porganization-backup`) e um token de API restrito a esse bucket
   (leitura e escrita de objetos).
2. Crie `/etc/porganization/backup.env` (`chmod 600`, dono root, **fora do repositório**):

```
RESTIC_REPOSITORY=s3:https://<ACCOUNT_ID>.r2.cloudflarestorage.com/porganization-backup
RESTIC_PASSWORD=<senha-do-repositorio>
AWS_ACCESS_KEY_ID=<access-key-do-r2>
AWS_SECRET_ACCESS_KEY=<secret-do-r2>
```

   `POSTGRES_USER` e `POSTGRES_DB` são opcionais: sem eles, o backup e o restore check usam o
   usuário e o banco do próprio container `porg-postgres` (os do compose, `DB_USER` e `DB_NAME`).
   Só acrescente as duas linhas se quiser outro usuário ou banco. `POSTGRES_CONTAINER` e
   `BACKUP_DIR` também são opcionais (padrões `porg-postgres` e `/var/backups/porganization`).

3. Instale `restic`, rode `restic init` uma vez com essas variáveis e instale as unidades:

```bash
install -d /opt/porganization && git clone <repo> /opt/porganization   # ou copie deploy/backup
cd /opt/porganization
cp deploy/backup/porg-backup.{service,timer} /etc/systemd/system/
systemctl daemon-reload && systemctl enable --now porg-backup.timer
systemctl start porg-backup.service && journalctl -u porg-backup.service
```

   O `systemctl start` só funciona com o `porg-postgres` no ar. Antes da primeira subida (seção 8),
   instale e ative o timer e deixe a primeira execução para depois dela.

O script faz `pg_dump -Fc` de dentro do container `porg-postgres`, envia ao restic, mantém
7 diários, 4 semanais e 6 mensais e guarda só 2 dias de cópia local em `/var/backups/porganization`.

Teste a restauração periodicamente (por exemplo, mensal):
`set -a; . /etc/porganization/backup.env; set +a; deploy/backup/porg-restore-check.sh`.
Ele restaura o último snapshot num Postgres descartável e compara as contagens de linhas.

## 7. Segredos

- Nunca no Git. Senhas, chaves JWT, credenciais do R2 e `RESTIC_PASSWORD` ficam em arquivos
  `chmod 600` na VPS (`/etc/porganization/*.env`) e **também** num cofre de segredos
  (gerenciador de senhas da equipe), porque perder a `RESTIC_PASSWORD` torna os backups ilegíveis.
- Guarde no cofre: senha do Postgres, `AUTH_JWT_PRIVATE_KEY`, `RESTIC_PASSWORD`, chaves do R2 e a chave SSH de deploy.
- Rode `bash scripts/check-secrets.sh` antes de commitar.

## 8. Primeira subida

O banco começa vazio: não há dados nem usuários para migrar do Supabase. O Flyway cria as
tabelas na primeira subida da API e a conta é criada de novo pelo app.

Antes da virada, ensaie tudo na sua máquina com `bash scripts/test-primeira-subida.sh`: ele sobe
o mesmo compose com o override `deploy/docker-compose.test.yml` (Mailpit no lugar do SMTP, API só
em 127.0.0.1) e derruba tudo no fim, inclusive os volumes.

1. **Copie os arquivos para a VPS** antes do primeiro deploy. Da sua máquina, na raiz do
   repositório, com o usuário `deploy` da seção 1:

   Crie a pasta como root, na mesma sessão da seção 1 (o `deploy` não tem senha para o `sudo`):
   `install -d -o deploy -g deploy /opt/porganization`. Depois, da sua máquina:

   ```bash
   scp deploy/docker-compose.yml deploy/deploy.sh deploy/confirmar-conta.sh \
     deploy@<IP_DA_VPS>:/opt/porganization/
   ```

   O `docker-compose.yml` e o `deploy.sh` são os mesmos que o deploy do GitHub Actions copia
   depois a cada versão. O `confirmar-conta.sh` só chega à VPS por esse `scp`.

2. **Gere a `AUTH_JWT_PRIVATE_KEY`** numa máquina com Node 18+ (uma chave nova, só da produção):

   ```bash
   node -e "crypto.subtle.generateKey({name:'ECDSA',namedCurve:'P-256'},true,['sign']).then(k=>crypto.subtle.exportKey('jwk',k.privateKey)).then(j=>console.log(JSON.stringify({...j,kid:'k1',alg:'ES256',use:'sig'})))"
   ```

   Guarde a saída no cofre de segredos (seção 7). Nunca reaproveite a chave de teste.

3. **Preencha o `.env`** em `/opt/porganization` a partir de `deploy/.env.example` (`chmod 600`):
   - `DB_PASSWORD` (senha forte nova) e `AUTH_JWT_PRIVATE_KEY` (entre aspas simples, numa linha só);
   - `TRAEFIK_NETWORK` e `TRAEFIK_CERTRESOLVER` (seção 5), `FRONTEND_ORIGIN` e `APP_URL`;
   - SMTP: `MAIL_HOST` e `MAIL_PORT`;
   - `MAIL_USERNAME`, `MAIL_PASSWORD` e `MAIL_FROM` são obrigatórios: o SMTP da API sempre autentica,
     e sem eles o cadastro responde 202, mas o e-mail de confirmação não sai.

4. **Suba o stack** com o compose da VPS e espere a API ficar healthy. A imagem fica no GitHub
   Container Registry: antes do pull, entre no `ghcr.io` com o seu usuário do GitHub e um token
   com o escopo `read:packages` (o comando pede o token; não o grave em arquivo do repositório):

   ```bash
   cd /opt/porganization
   docker login ghcr.io -u <seu-usuario-do-github>
   docker compose pull
   docker compose up -d --wait
   docker compose ps
   ```

   Confira `https://porg-api.lynxpdv.cloud/api/health` (deve responder `UP`).

5. **Crie a conta pelo app**, na tela de cadastro, com o seu e-mail e uma senha nova.

6. **Confirme a conta pelo link do e-mail.** Se o e-mail não chegar, veja o log da API e procure
   a mensagem "Falha ao enviar e-mail de cadastro":

   ```bash
   cd /opt/porganization
   docker compose logs porg-api | grep "Falha ao enviar"
   ```

   Enquanto o SMTP não funciona, confirme direto no banco com o script copiado no passo 1
   (ele não imprime hash nem token):

   ```bash
   bash /opt/porganization/confirmar-conta.sh <seu-email>
   ```

   Ele sai 0 se confirmou ou se a conta já estava confirmada, e sai diferente de 0 se não existe
   conta com esse e-mail. Depois disso o login funciona.
