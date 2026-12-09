# Hospedagem

Como a POC roda fora da máquina de quem desenvolve: uma VM Linux com Docker Compose e o Caddy gerando o HTTPS (Stack, seção 3). A VM é uma instância EC2 da AWS, criada como descrito em [Criar a instância na AWS](#criar-a-instância-na-aws). Para reverter uma versão, siga o [roteiro de reversão](reversao.md).

## Arquitetura

Os dois ambientes ficam na mesma VM, cada um em um projeto Compose próprio, com banco, Redis e volumes separados. O Caddy fica em um terceiro projeto, porque só um processo pode usar as portas 80 e 443. Assim, um deploy em homologação nunca reinicia o proxy nem a aplicação do piloto.

```mermaid
flowchart LR
    internet((Internet)) -- "80 e 443" --> caddy

    subgraph vm["EC2 Ubuntu 24.04 (security group: 80 e 443 públicas; 22 só para o grupo)"]
        caddy["poc23-borda<br/>Caddy"]

        subgraph homologacao["poc23-homologacao"]
            appH["app :8080"] --> pgH[("postgres")]
            appH --> redisH[("redis")]
        end

        subgraph piloto["poc23-piloto"]
            appP["app :8080"] --> pgP[("postgres")]
            appP --> redisP[("redis")]
        end

        caddy -- "rede poc23-borda-homologacao" --> appH
        caddy -- "rede poc23-borda-piloto" --> appP
    end

    gha["GitHub Actions"] -. "usuário IAM: abre a 22 para o IP do runner" .-> sg[["Security group"]]
    gha -. "SSH como deploy" .-> vm
    gha -. "imagem" .-> ghcr[("GHCR")]
    ghcr -. "docker pull" .-> vm
```

| Peça | Onde está | O que faz |
| --- | --- | --- |
| Caddy | [infra/docker-compose.borda.yml](https://github.com/lab-simulacoes-conversacionais/lab-simulacoes-conversacionais/blob/main/infra/docker-compose.borda.yml), [infra/Caddyfile](https://github.com/lab-simulacoes-conversacionais/lab-simulacoes-conversacionais/blob/main/infra/Caddyfile) | Gera os certificados da Let's Encrypt, redireciona HTTP para HTTPS, envia HSTS e bloqueia `/actuator/*`, menos `/actuator/health`, que leva até a porta de gerenciamento (8081). |
| Stack de um ambiente | [infra/docker-compose.yml](https://github.com/lab-simulacoes-conversacionais/lab-simulacoes-conversacionais/blob/main/infra/docker-compose.yml) | Aplicação, PostgreSQL, Redis e Prometheus. Só a interface do Prometheus publica porta, e só em `127.0.0.1` da VM. |
| Prometheus | [infra/prometheus/prometheus.yml](https://github.com/lab-simulacoes-conversacionais/lab-simulacoes-conversacionais/blob/main/infra/prometheus/prometheus.yml) | Lê as métricas da aplicação pela porta de gerenciamento, a cada 15 s ([observabilidade](../ies/observabilidade.md)). |
| Scripts | [scripts/](https://github.com/lab-simulacoes-conversacionais/lab-simulacoes-conversacionais/tree/main/scripts) | Deploy, reversão, backup e restauração. Rodam na VM. |
| Provisionamento | [infra/provision.sh](https://github.com/lab-simulacoes-conversacionais/lab-simulacoes-conversacionais/blob/main/infra/provision.sh) | Prepara uma VM do zero e pode rodar de novo a qualquer momento. |
| Pipeline | [.github/workflows/](https://github.com/lab-simulacoes-conversacionais/lab-simulacoes-conversacionais/tree/main/.github/workflows) | Testes, imagem, deploy e reversão. |
| Políticas da AWS | [infra/aws/](https://github.com/lab-simulacoes-conversacionais/lab-simulacoes-conversacionais/tree/main/infra/aws) | Permissão do usuário IAM que a pipeline usa para abrir e fechar a 22 no security group. |

### Portas e redes

| Porta | Quem escuta | Acesso |
| --- | --- | --- |
| 22 | SSH da VM | Só com chave. Root e senha recusados. O ufw libera, mas o security group só aceita os IPs do grupo e, durante um deploy ou reversão, o IP do runner. |
| 80 e 443 | Caddy | Público. A 80 só redireciona para a 443. |
| 8080 | Aplicação | Só o Caddy, pela rede `poc23-borda-<ambiente>`. |
| 8081 | Actuator da aplicação (porta de gerenciamento) | O healthcheck do contêiner, o Prometheus do mesmo ambiente, pela rede interna, e o Caddy, só para `/actuator/health`. Nunca publicada. |
| 5432 e 6379 | PostgreSQL e Redis | Só a aplicação do mesmo ambiente, pela rede interna, que não tem saída para a internet. |
| 9090 e 9091 | Interface do Prometheus da homologação e do piloto (`PROMETHEUS_PORT`) | Só em `127.0.0.1` da VM, vista por túnel SSH: `ssh -N -L 9090:127.0.0.1:9090 USUARIO@VM`. |

Cada ambiente tem a sua rede até o Caddy, então a aplicação de homologação não alcança a do piloto. O ufw não protege portas publicadas pelo Docker, porque o Docker escreve as próprias regras de iptables. Por isso a regra é que só o Caddy publica portas para fora da VM; a interface do Prometheus é publicada só em `127.0.0.1`, que o Docker não abre para fora. Na AWS, o security group fica na frente de tudo e é a primeira barreira.

### Ambientes

| Ambiente | Domínio | Recebe | Aprovação |
| --- | --- | --- | --- |
| `homologacao` | `DOMINIO_HOMOLOG` | Cada merge na main, com a imagem `sha-<commit>` | Nenhuma |
| `piloto` | `DOMINIO_PILOTO` | Cada tag `v*` (v0.1.0 na E1, v0.2.0, v0.3.0, v1.0.0 na E4 e v1.1.0 na E5) | Um dos revisores do Environment `piloto` |

O piloto só aceita tags de entrega, e os scripts recusam `sha-` e `latest` nele. A imagem nunca usa `latest`: a tag no ar fica em `IMAGE_TAG`, no `.env` do ambiente, e cada troca é registrada em `historico-deploys.log`.

As duas VMs usam o perfil `prod` do Spring. A configuração dele está em `application-prod.properties`.

### Arquivos na VM

```
/opt/poc23/
├── borda/                    Caddy: .env, Caddyfile, sites/, docker-compose.borda.yml
├── homologacao/
│   ├── .env                  segredos e IMAGE_TAG (permissão 600)
│   ├── historico-deploys.log cada deploy e reversão, com data e hora
│   ├── backups/              dumps diários (permissão 700)
│   ├── infra/                docker-compose.yml da versão implantada
│   ├── prometheus/           prometheus.yml da versão implantada
│   └── scripts/              scripts da versão implantada
└── piloto/                   igual à homologação
```

O deploy copia `infra/docker-compose.yml`, `scripts/` e `infra/prometheus/` (para `prometheus/`) para a VM na versão da tag implantada, e sobe a aplicação e depois o Prometheus. Se o Prometheus não subir, a aplicação continua no ar, a falha vai para o `historico-deploys.log` e o job mostra um aviso no resumo. Mudanças no Caddyfile não vão pelo deploy, porque afetam os dois ambientes: para aplicá-las, atualize o clone na VM (`git pull` na main) e rode `sudo infra/provision.sh homologacao piloto`. Antes de instalar a configuração nova em `/opt/poc23/borda`, o script a passa pelo `caddy validate`; se ela for inválida, ele para com erro sem trocar nenhum arquivo, e o Caddy segue com a anterior. O script só copia o compose, os scripts e o `prometheus/` de um ambiente que ainda não os tem, então não troca a versão que o deploy deixou.

## Segredos

| Segredo | Onde fica |
| --- | --- |
| Senhas do PostgreSQL e do Redis, chave da OpenAI | `/opt/poc23/<ambiente>/.env`, só na VM |
| Domínios e e-mail da Let's Encrypt | `/opt/poc23/borda/.env`, só na VM |
| Chave SSH de deploy, host e `known_hosts` | Secrets dos Environments `homologacao` e `piloto` no GitHub |
| Chave do usuário IAM `poc23-deploy`, região e security group da AWS | Secrets dos Environments `homologacao` e `piloto` no GitHub |
| Token do SonarCloud | Secret do repositório |

O repositório só tem os modelos [infra/.env.example](https://github.com/lab-simulacoes-conversacionais/lab-simulacoes-conversacionais/blob/main/infra/.env.example) e [infra/.env.borda.example](https://github.com/lab-simulacoes-conversacionais/lab-simulacoes-conversacionais/blob/main/infra/.env.borda.example), sem valores reais. Gere as senhas com `openssl rand -hex 24`. Senhas só com letras e números evitam problemas com o `$`, que o Compose interpreta.

### O `.env` da instância

O `.env` de cada ambiente é a única fonte de verdade da chave da OpenAI e da senha do banco. Esses valores não ficam nos secrets do GitHub, e a pipeline nunca os lê nem escreve.

- **Fora do git:** o arquivo fica em `/opt/poc23/<ambiente>/.env`, fora do clone, e o `.gitignore` ignora qualquer `.env`. O repositório só tem o modelo vazio.
- **Permissão 600, dono `deploy`:** só o usuário que roda o Docker Compose lê o arquivo. O `provision.sh` aplica isso toda vez que roda, mesmo em um `.env` que já existia. Para conferir: `sudo sh -c 'ls -l /opt/poc23/*/.env'` deve mostrar `-rw------- deploy deploy` nas três linhas. Sem o `sudo sh -c`, o administrador não enxerga dentro das pastas, que são do `deploy` com permissão 750.
- **Edição:** como administrador, com `sudoedit /opt/poc23/<ambiente>/.env`, que mantém o dono e a permissão.
- **Backup dos valores:** no gerenciador de senhas da equipe, uma entrada por ambiente. Nunca no repositório, em issue, PR ou chat. Se a instância for perdida, o `.env` é recriado a partir de lá.
- **Senha do banco:** o PostgreSQL grava a senha no volume na primeira subida. Trocar só o `.env` impede a aplicação de conectar: troque primeiro no banco (`ALTER USER`), depois no `.env` e no gerenciador de senhas.
- **Primeiro administrador:** no primeiro deploy de cada ambiente, defina `ADMIN_INICIAL_EMAIL` e `ADMIN_INICIAL_SENHA` no `.env` (a senha com `openssl rand -hex 24`, guardada no gerenciador de senhas). A aplicação cria o administrador ao subir, se ainda não houver nenhum. Depois do primeiro login, apague as duas linhas do `.env`: elas passam a ser ignoradas.
- **Chave da OpenAI:** troque no `.env` e no gerenciador de senhas, e rode o `deploy.sh` com a tag atual para a aplicação reler o valor.

A única chave da AWS no GitHub é a do usuário IAM `poc23-deploy`, que só pode abrir e fechar regras no security group da instância. Com ela, ninguém liga, desliga ou cria instâncias, nem lê dados. O ideal seria uma role assumida por OIDC, sem chave guardada, mas o plano gratuito da AWS bloqueia os provedores de identidade do IAM até a conta ativar os recursos avançados. Se a conta sair do plano gratuito, vale trocar. Se a chave vazar, desative-a no console (*IAM*, *Usuários*, `poc23-deploy`, *Credenciais de segurança*) e crie outra.

O usuário `deploy` não tem sudo, mas está no grupo `docker`, e quem controla o Docker controla a VM. Por isso a chave de deploy fica só nos secrets do GitHub e não é reaproveitada para mais nada.

## Criar a instância na AWS

Faça no console da AWS, na mesma região do começo ao fim (por exemplo `us-east-1`).

1. **Security group** (*EC2*, *Security Groups*, *Create security group*), na VPC padrão, chamado `poc23`:
   - entrada `HTTP` (80) e `HTTPS` (443) de `0.0.0.0/0` e `::/0`;
   - entrada `SSH` (22) só do IP de cada integrante, com `/32` e o nome da pessoa na descrição. Para saber o seu IP, use `curl https://checkip.amazonaws.com`;
   - saída liberada, que é o padrão.

   Anote o ID (`sg-...`). Não abra a 22 para `0.0.0.0/0`: a pipeline cria a própria regra temporária a cada execução.

2. **Instância** (*EC2*, *Launch instance*):
   - AMI **Ubuntu Server 24.04 LTS** (x86_64);
   - tipo **c7i-flex.large** (2 vCPU, 4 GB), que aguenta os dois ambientes. Contas criadas depois de 15/07/2025 têm esse tipo no plano gratuito, pago com os créditos. Em contas antigas, o gratuito é só o `t3.micro` (1 GB), que não roda as duas JVMs. Filtre por *Free tier eligible* e confira o custo antes de criar;
   - par de chaves seu (ed25519), que vira a chave do usuário administrador `ubuntu`;
   - security group `poc23`;
   - disco de 30 GB gp3, o limite do nível gratuito. Basta para os dois bancos e 14 dias de backup.

3. **Elastic IP** (*EC2*, *Elastic IPs*, *Allocate*), associado à instância. Assim o IP não muda quando a instância reinicia, e o domínio continua valendo.

4. **Domínios:** use o sslip.io, que resolve o próprio IP que está no nome e não exige cadastro. Com o Elastic IP `3.91.10.20`:

   ```
   DOMINIO_HOMOLOG=homologacao.3-91-10-20.sslip.io
   DOMINIO_PILOTO=piloto.3-91-10-20.sslip.io
   ```

   Confira com `dig +short piloto.3-91-10-20.sslip.io`. Se a Let's Encrypt recusar o certificado por limite de emissões do sslip.io, troque para o nip.io (`piloto.3-91-10-20.nip.io`) ou para um domínio próprio.

5. **Usuário IAM da pipeline** (*IAM*, *Usuários do IAM*, *Criar usuário*), chamado `poc23-deploy`, sem acesso ao console e sem nenhuma política anexada na criação. Depois, abra o usuário:
   - *Adicionar permissões*, *Criar política em linha*, *JSON*: cole [infra/aws/permissao-deploy.json](https://github.com/lab-simulacoes-conversacionais/lab-simulacoes-conversacionais/blob/main/infra/aws/permissao-deploy.json), trocando `REGIAO`, `ID_DA_CONTA` (número de 12 dígitos no menu da conta, no canto superior direito) e `ID_DO_SG`. Ela só permite abrir e fechar regras nesse security group. Dê o nome `poc23-abrir-ssh`;
   - *Credenciais de segurança*, *Criar chave de acesso*, caso de uso *Aplicação em execução fora da AWS*. Copie o *ID da chave de acesso* e a *Chave de acesso secreta* direto para os secrets dos Environments (checklist abaixo). A chave secreta só aparece uma vez: não salve em arquivo nem cole em chat.

6. **Provisione** como em [Provisionar uma VM do zero](#provisionar-uma-vm-do-zero), entrando como `ubuntu@ELASTIC_IP`. O `ubuntu` já está no grupo `sudo` e tem a sua chave, como o script exige.

### Como a pipeline entra pela 22

O `deploy.yml` e o `rollback.yml` fazem, nesta ordem:
1. entram na AWS com a chave do usuário `poc23-deploy`;
2. descobrem o IP público do runner e criam no security group uma regra da 22 só para ele, com a descrição `github-actions-run-<id da execução>`;
3. entram por SSH como `deploy` e rodam o script;
4. removem a regra, mesmo se algum passo falhar.

No piloto, a regra só é criada depois da aprovação do Environment, quando os passos começam a rodar. Se um job for cancelado à força e a regra ficar para trás, apague no console qualquer regra `github-actions-run-*` do security group.

## Provisionar uma VM do zero

Pré-requisitos:
- **VM:** Ubuntu 24.04 LTS com pelo menos 2 vCPU, 4 GB de RAM e 30 GB de disco, para os dois ambientes.
- **Acesso administrativo:** um usuário administrador que não seja root, no grupo `sudo` e com a sua chave SSH em `~/.ssh/authorized_keys`. O script se recusa a rodar sem isso, porque desativa o login de root e por senha.

1. Gere a chave de deploy na sua máquina. A pública vai para a VM e a privada, para o GitHub:

   ```
   ssh-keygen -t ed25519 -N "" -C "github-actions-deploy" -f deploy
   scp deploy.pub admin@IP_DA_VM:
   ```

2. Na VM, clone o repositório e provisione os dois ambientes:

   ```
   git clone https://github.com/lab-simulacoes-conversacionais/lab-simulacoes-conversacionais.git
   cd lab-simulacoes-conversacionais
   sudo infra/provision.sh --chave-deploy ~/deploy.pub homologacao piloto
   ```

   O script instala o Docker pelo repositório oficial e cria o usuário `deploy`. Também deixa o SSH aceitando só chave, liga o ufw com 22, 80 e 443, ativa as atualizações de segurança automáticas, configura a rotação de logs do Docker, cria `/opt/poc23` e instala os timers de backup.

3. Preencha os três `.env` com `sudoedit`: `/opt/poc23/homologacao/.env`, `/opt/poc23/piloto/.env` e `/opt/poc23/borda/.env`. O script já deixa `PROMETHEUS_PORT=9091` no `.env` do piloto, para não disputar a porta 9090 com a homologação na mesma VM.

4. Rode o script de novo. A chave de deploy já está instalada, então o `--chave-deploy` pode ficar de fora:

   ```
   sudo infra/provision.sh homologacao piloto
   ```

   Com a borda preenchida, o Caddy sobe e pede os certificados. Rodar de novo nunca sobrescreve `.env`, backups nem histórico, e não tira o site do ar: o Docker só é instalado numa VM que ainda não o tem, porque atualizá-lo reinicia todos os containers. O `--chave-deploy` só é obrigatório enquanto o usuário `deploy` não tem nenhuma chave autorizada, e informá-lo de novo acrescenta a chave sem apagar as outras.

Com duas VMs, rode o script em cada uma só com o ambiente dela, por exemplo `... --chave-deploy ~/deploy.pub piloto`, e deixe vazio o domínio do outro ambiente na borda.

## Checklist de ações manuais

Estes passos não podem ser feitos pelo repositório. Siga na ordem.

- [ ] **Criar na AWS** o security group, a instância, o Elastic IP e o usuário IAM da pipeline (passos 1 a 5 de [Criar a instância na AWS](#criar-a-instância-na-aws)).
- [x] **Escolher os domínios** do sslip.io com o Elastic IP (passo 4). Com domínio próprio, crie registros DNS `A` apontando para o Elastic IP. A Let's Encrypt só emite o certificado depois que o DNS responde.
- [ ] **Gerar a chave SSH de deploy** (passo 1 acima).
- [x] **Rodar o `provision.sh`**, preencher os `.env` e rodar de novo (passos 2 a 4). Guarde os valores dos `.env` no gerenciador de senhas da equipe (veja [O `.env` da instância](#o-env-da-instância)).
- [ ] **Tornar público o pacote no GHCR:** em *Packages* da organização, abra `lab-simulacoes-conversacionais`, depois *Package settings* e *Change visibility*, e escolha *Public*. Assim a VM baixa a imagem sem token. Se a organização bloquear pacotes públicos, libere em *Settings*, *Packages*.
- [ ] **Criar o Environment `homologacao`** em *Settings*, *Environments*, com *Deployment branches and tags* restrito à branch `main`.
- [ ] **Criar o Environment `piloto`** com:
  - *Required reviewers*: as duas pessoas combinadas.
  - *Deployment branches and tags*: branch `main` (usada pelo deploy manual e pela reversão) e tags `v*`.
  - *Prevent self-review* desligado, para que quem dispara a reversão em emergência também possa aprovar.
- [ ] **Cadastrar os secrets nos dois Environments.** Com uma VM só, os valores são os mesmos:
  - `DEPLOY_HOST`: IP ou nome da VM.
  - `DEPLOY_SSH_KEY`: conteúdo do arquivo `deploy` (a chave privada).
  - `DEPLOY_KNOWN_HOSTS`: saída de `ssh-keyscan -t ed25519 IP_DA_VM`. Antes, confira que a impressão digital bate com a do console da VM: `ssh-keygen -lf /etc/ssh/ssh_host_ed25519_key.pub`.
  - `AWS_ACCESS_KEY_ID` e `AWS_SECRET_ACCESS_KEY`: a chave de acesso do usuário `poc23-deploy`.
  - `AWS_REGION`: região da instância, por exemplo `us-east-1`.
  - `AWS_SECURITY_GROUP_ID`: ID do security group `poc23`.
- [ ] **Apagar a chave privada `deploy` da sua máquina** depois de cadastrá-la.
- [ ] **Criar a variável de repositório `DEPLOY_HABILITADO=true`** em *Settings*, *Secrets and variables*, *Actions*, *Variables*. Sem ela, o CI pula os deploys, para a main não ficar vermelha enquanto a VM não existe.
- [ ] **Fazer o primeiro deploy na homologação:** ele acontece no próximo merge na main. Para não esperar, rode na VM o deploy com a tag `sha-` do último commit da main:

  ```
  ssh deploy@IP_DA_VM /opt/poc23/homologacao/scripts/deploy.sh homologacao sha-1234567
  ```

- [ ] **Conferir os critérios de aceite** de fora da VM. Troque `DOMINIO` pelo domínio do piloto:

  ```
  curl -sI http://DOMINIO | grep -iE '^(HTTP|location)'     # 308 para https://
  curl -sI https://DOMINIO | grep -i strict-transport        # HSTS presente
  curl -s -o /dev/null -w '%{http_code}\n' https://DOMINIO/actuator/env   # 404
  curl -s -o /dev/null -w '%{http_code}\n' https://DOMINIO/actuator/prometheus   # 404
  for p in 2019 5432 6379 8080 8081 9090 9091; do nc -zv -w 3 DOMINIO $p; done   # todas recusadas
  ```

- [ ] **Publicar a tag `v0.1`,** aprovar o deploy no piloto e fazer o [teste de reversão](reversao.md#teste-de-reversão) na VM, registrando o tempo.
- [ ] **Conferir o security group** depois de cada execução da pipeline: só podem sobrar as regras da 22 dos integrantes, sem nenhuma `github-actions-run-*`.

## Backups

O `poc23-backup@<ambiente>.timer` roda o [scripts/backup-postgres.sh](https://github.com/lab-simulacoes-conversacionais/lab-simulacoes-conversacionais/blob/main/scripts/backup-postgres.sh) todo dia por volta das 3h (horário de Brasília), fora do horário letivo. O deploy no piloto também gera um backup antes de trocar a versão. Para rodar à mão:

```
/opt/poc23/piloto/scripts/backup-postgres.sh piloto
```

- **Formato:** `pg_dump -Fc` em `/opt/poc23/<ambiente>/backups/poc23-<ambiente>-<data>-<hora>.dump`. Cada arquivo é conferido com `pg_restore --list` antes de ganhar o nome final.
- **Retenção:** arquivos mais antigos que `BACKUP_RETENCAO_DIAS` (padrão 14) são apagados a cada backup.
- **Conferir se está rodando:** `systemctl list-timers 'poc23-*'` e `journalctl -u poc23-backup@piloto`. Uma falha aparece em `systemctl --failed`.
- **Restaurar:** [scripts/restore-postgres.sh](https://github.com/lab-simulacoes-conversacionais/lab-simulacoes-conversacionais/blob/main/scripts/restore-postgres.sh) `<ambiente> <arquivo>`. O script pede para digitar o nome do ambiente, guarda o estado atual em um backup novo, para a aplicação, recria o banco e restaura. Tudo o que foi gravado depois do backup se perde.

**Os backups contêm as conversas das sessões.** O RN-33 manda excluir as conversas 90 dias depois do fim da POC. A exclusão é feita pela aplicação, uma vez por dia, quando `RETENCAO_FIM_DA_POC` (o último dia da POC, `AAAA-MM-DD`) está definida no `.env` do ambiente; sem ela, nada é apagado. Com a retenção de 14 dias, as cópias que ainda tinham essas conversas expiram no máximo 14 dias depois da exclusão. Não aumente a retenção sem rever esse prazo, e não copie backups para fora da VM sem combinar com o grupo.

**Risco aceito:** por enquanto não há cópia externa, então os backups ficam no mesmo disco da VM. Se a VM ou o disco forem perdidos, os backups vão junto. Se o grupo definir um destino externo, ele precisa da mesma retenção.

## Operação do dia a dia

Na VM, como `deploy`:

```
cd /opt/poc23/piloto
docker compose -p poc23-piloto --env-file .env -f infra/docker-compose.yml ps
docker compose -p poc23-piloto --env-file .env -f infra/docker-compose.yml logs --tail 200 app
tail historico-deploys.log
grep IMAGE_TAG .env
```

- **Deploy no piloto sem tag nova:** em *Actions*, abra *Deploy*, clique em *Run workflow* e informe a tag.
- **Sessões:** ficam na memória da aplicação, então todo deploy ou reversão desloga quem estiver conectado. Faça deploy no piloto fora do horário de aula.
- **Logs do Docker:** cada container guarda até 5 arquivos de 10 MB.
- **Atualizações de segurança:** o Ubuntu as instala sozinho, sem reiniciar a VM. Reinicie em um horário sem aula quando `/var/run/reboot-required` existir.

## Validação local

O mesmo proxy pode ser testado na sua máquina, sem domínio, com o `docker-compose.local.yml`. Ele troca os sites por versões com `tls internal` e publica as portas 8088 e 8443 só em `127.0.0.1`.

```
docker network create poc23-borda-homologacao
docker network create poc23-borda-piloto
ACME_EMAIL=dev@exemplo.org docker compose -f infra/docker-compose.borda.yml -f infra/docker-compose.local.yml up -d
```

Para simular uma VM, monte em um diretório qualquer a estrutura de `/opt/poc23/homologacao`:
- crie `infra/` e copie para ele o `docker-compose.yml`;
- copie para a raiz a pasta `scripts/` e o `.env.example`, renomeado para `.env` e preenchido;
- se as imagens vierem de um registry local, acrescente `IMAGE_REPO` ao `.env`.

Depois rode os scripts com `POC23_RAIZ` apontando para esse diretório:

```
export POC23_RAIZ=/caminho/para/poc23
scripts/deploy.sh homologacao v0.0.1
curl -k --resolve homologacao.localhost:8443:127.0.0.1 https://homologacao.localhost:8443/actuator/health
```
