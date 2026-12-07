#!/usr/bin/env bash
# Prepara uma VM Ubuntu 24.04 para os ambientes informados. Pode rodar de novo a qualquer momento: não
# sobrescreve os .env, os backups nem os arquivos que o deploy mantém na versão da tag implantada. Rode a
# partir de um clone do repositório, com sudo.
#
# Uso: sudo infra/provision.sh [--chave-deploy <arquivo.pub>] <ambiente> [ambiente...]
# A chave de deploy é obrigatória só no primeiro provisionamento. Exemplo, com os dois ambientes na mesma VM:
#   sudo infra/provision.sh --chave-deploy deploy.pub homologacao piloto
# Para rodar de novo depois, por exemplo para aplicar um Caddyfile novo:
#   sudo infra/provision.sh homologacao piloto
set -euo pipefail

RAIZ=/opt/poc23
USUARIO_DEPLOY=deploy
FUSO=America/Sao_Paulo
REPO=$(dirname "$(dirname "$(readlink -f "$0")")")

log() {
    printf '\n==> %s\n' "$*"
}

falhar() {
    printf 'ERRO: %s\n' "$*" >&2
    exit 1
}

conferir_requisitos() {
    [[ $EUID -eq 0 ]] || falhar "rode com sudo."

    # shellcheck disable=SC1091 # Arquivo do sistema.
    source /etc/os-release
    [[ "$ID" == ubuntu ]] || falhar "este script é para Ubuntu, e esta VM usa $ID."

    # O SSH vai recusar root e senha, e o usuário deploy não tem sudo. Sem outro administrador com
    # chave, ninguém mais conseguiria administrar a VM.
    local admin=${SUDO_USER:-}
    [[ -n "$admin" && "$admin" != root ]] ||
        falhar "entre com um usuário administrador (não root) e rode com sudo."
    id -nG "$admin" | grep -qw sudo || falhar "$admin precisa estar no grupo sudo."
    local chaves
    chaves="$(getent passwd "$admin" | cut -d: -f6)/.ssh/authorized_keys"
    tem_chave_ssh "$chaves" || falhar "$admin precisa ter uma chave em $chaves antes de desativar o login por senha."
}

# Só instala numa VM sem Docker. Atualizar o docker-ce reinicia o dockerd, o que derrubaria a aplicação, o
# PostgreSQL e o Caddy de todos os ambientes; atualizar o Docker de uma VM no ar é uma tarefa à parte.
instalar_docker() {
    log "Docker Engine e plugin Compose"
    if command -v docker &>/dev/null && docker compose version &>/dev/null; then
        printf 'Já instalados; o Docker não é atualizado aqui.\n'
        systemctl enable --now docker
        return 0
    fi
    apt-get update -qq
    apt-get install -y -qq ca-certificates curl

    install -m 0755 -d /etc/apt/keyrings
    curl -fsSL https://download.docker.com/linux/ubuntu/gpg -o /etc/apt/keyrings/docker.asc
    chmod a+r /etc/apt/keyrings/docker.asc

    # shellcheck disable=SC1091 # Arquivo do sistema.
    source /etc/os-release
    cat >/etc/apt/sources.list.d/docker.sources <<EOF
Types: deb
URIs: https://download.docker.com/linux/ubuntu
Suites: $VERSION_CODENAME
Components: stable
Signed-By: /etc/apt/keyrings/docker.asc
EOF
    apt-get update -qq
    apt-get install -y -qq docker-ce docker-ce-cli containerd.io docker-buildx-plugin docker-compose-plugin
    systemctl enable --now docker
}

configurar_logs_docker() {
    log "Rotação de logs do Docker"
    local novo
    novo=$(mktemp)
    cat >"$novo" <<'EOF'
{
  "log-driver": "json-file",
  "log-opts": {
    "max-size": "10m",
    "max-file": "5"
  }
}
EOF
    # Reiniciar o Docker derruba os containers por instantes, então só reinicia se algo mudou.
    if cmp -s "$novo" /etc/docker/daemon.json; then
        rm -f "$novo"
    else
        install -m 0644 "$novo" /etc/docker/daemon.json
        rm -f "$novo"
        systemctl restart docker
    fi
}

# Exige uma linha de chave de fato: um arquivo só com comentários ou linhas em branco não deixa ninguém entrar.
# O tipo da chave pode vir depois de opções, como from="...", por isso não precisa estar no começo da linha.
tem_chave_ssh() {
    local arquivo=$1
    [[ -r "$arquivo" ]] || return 1
    # Um awk só, e não grep -v | grep -q: com pipefail, o grep -q sai cedo, o primeiro morre por SIGPIPE e a
    # checagem falharia mesmo com chave.
    awk '!/^[[:space:]]*#/ && /(^|[[:space:]])(ssh-|ecdsa-|sk-)[^[:space:]]+[[:space:]]+[A-Za-z0-9+\/=]+/ { achou = 1; exit }
         END { exit !achou }' "$arquivo"
}

deploy_ja_tem_chave() {
    local home
    home=$(getent passwd "$USUARIO_DEPLOY" | cut -d: -f6) || return 1
    [[ -n "$home" ]] || return 1
    tem_chave_ssh "$home/.ssh/authorized_keys"
}

criar_usuario_deploy() {
    local chave_publica=$1
    log "Usuário $USUARIO_DEPLOY"
    id "$USUARIO_DEPLOY" &>/dev/null || useradd --create-home --shell /bin/bash "$USUARIO_DEPLOY"
    usermod --lock "$USUARIO_DEPLOY"
    usermod --append --groups docker "$USUARIO_DEPLOY"

    local dir_ssh
    dir_ssh="$(getent passwd "$USUARIO_DEPLOY" | cut -d: -f6)/.ssh"
    install -d -m 700 -o "$USUARIO_DEPLOY" -g "$USUARIO_DEPLOY" "$dir_ssh"
    touch "$dir_ssh/authorized_keys"
    # Sem chave nova, mantém as que já estão autorizadas.
    if [[ -n "$chave_publica" ]]; then
        grep -qxF "$(cat "$chave_publica")" "$dir_ssh/authorized_keys" || cat "$chave_publica" >>"$dir_ssh/authorized_keys"
    fi
    chown "$USUARIO_DEPLOY:$USUARIO_DEPLOY" "$dir_ssh/authorized_keys"
    chmod 600 "$dir_ssh/authorized_keys"
}

endurecer_ssh() {
    log "SSH só com chave e sem root"
    # O prefixo 00 vem antes do 50-cloud-init.conf, e no sshd vale o primeiro valor lido.
    local conf=/etc/ssh/sshd_config.d/00-poc23.conf
    cat >"$conf" <<'EOF'
PubkeyAuthentication yes
PasswordAuthentication no
KbdInteractiveAuthentication no
PermitRootLogin no
EOF
    mkdir -p /run/sshd
    if ! sshd -t; then
        rm -f "$conf"
        falhar "a configuração do SSH ficou inválida e foi desfeita."
    fi
    systemctl try-reload-or-restart ssh
}

configurar_firewall() {
    log "Firewall: só 22, 80 e 443"
    apt-get install -y -qq ufw
    ufw default deny incoming >/dev/null
    ufw default allow outgoing >/dev/null
    ufw allow 22/tcp >/dev/null
    ufw allow 80/tcp >/dev/null
    ufw allow 443/tcp >/dev/null
    ufw --force enable
}

ativar_atualizacoes_de_seguranca() {
    log "Atualizações de segurança automáticas"
    apt-get install -y -qq unattended-upgrades
    cat >/etc/apt/apt.conf.d/20auto-upgrades <<'EOF'
APT::Periodic::Update-Package-Lists "1";
APT::Periodic::Unattended-Upgrade "1";
EOF
}

copiar_se_ausente() {
    local origem=$1 destino=$2
    [[ -e "$destino" ]] || install -m 600 -o "$USUARIO_DEPLOY" -g "$USUARIO_DEPLOY" "$origem" "$destino"
    # Corrige também um .env que já existia: ele guarda segredos e só o usuário de deploy deve lê-lo.
    chown "$USUARIO_DEPLOY:$USUARIO_DEPLOY" "$destino"
    chmod 600 "$destino"
}

# Com os dois ambientes na mesma VM, os dois Prometheus não podem usar 127.0.0.1:9090. O piloto fica com 9091,
# inclusive num .env antigo, sem a variável. Uma porta já trocada à mão para outro valor é mantida.
ajustar_porta_do_prometheus_do_piloto() {
    local env=$1
    if grep -q '^PROMETHEUS_PORT=' "$env"; then
        sed -i 's/^PROMETHEUS_PORT=9090$/PROMETHEUS_PORT=9091/' "$env"
    else
        printf '\nPROMETHEUS_PORT=9091\n' >>"$env"
    fi
}

preparar_ambiente() {
    local ambiente=$1
    local dir="$RAIZ/$ambiente"
    log "Ambiente $ambiente em $dir"

    install -d -m 750 -o "$USUARIO_DEPLOY" -g "$USUARIO_DEPLOY" "$dir" "$dir/infra"
    # Os backups têm as conversas das sessões.
    install -d -m 700 -o "$USUARIO_DEPLOY" -g "$USUARIO_DEPLOY" "$dir/backups"

    copiar_se_ausente "$REPO/infra/.env.example" "$dir/.env"
    sed -i "s/^AMBIENTE=$/AMBIENTE=$ambiente/" "$dir/.env"
    if [[ "$ambiente" == piloto ]]; then
        ajustar_porta_do_prometheus_do_piloto "$dir/.env"
    fi

    # Só copia o que ainda não existe. Depois, o deploy mantém estes arquivos na versão da tag implantada, e
    # copiar os da main por cima deixaria o backup, a restauração e a reversão com um compose e scripts que
    # não batem com a versão no ar.
    [[ -e "$dir/infra/docker-compose.yml" ]] || cp "$REPO/infra/docker-compose.yml" "$dir/infra/"
    [[ -e "$dir/scripts" ]] || cp -r "$REPO/scripts" "$dir/"
    [[ -e "$dir/prometheus" ]] || cp -r "$REPO/infra/prometheus" "$dir/"
    chown -R "$USUARIO_DEPLOY:$USUARIO_DEPLOY" "$dir/infra" "$dir/scripts" "$dir/prometheus"

    docker network inspect "poc23-borda-$ambiente" &>/dev/null || docker network create "poc23-borda-$ambiente" >/dev/null
    systemctl enable --now "poc23-backup@$ambiente.timer"
}

instalar_timers_de_backup() {
    log "Timers de backup"
    install -m 0644 "$REPO/infra/systemd/poc23-backup@.service" "$REPO/infra/systemd/poc23-backup@.timer" /etc/systemd/system/
    systemctl daemon-reload
}

# Monta em $1 a configuração nova do Caddy, como ficará em $RAIZ/borda, mais um override do compose que troca só
# as montagens do Caddyfile e dos sites por estas cópias. O Compose junta as montagens pelo caminho no container.
montar_config_do_caddy() {
    local novo=$1 nome
    shift
    mkdir -p "$novo/sites"
    cp "$REPO/infra/Caddyfile" "$REPO/infra/docker-compose.borda.yml" "$novo/"
    for nome in "$@"; do
        cp "$REPO/infra/sites/$nome.caddy" "$novo/sites/"
    done
    cat >"$novo/validacao.yml" <<EOF
services:
  caddy:
    volumes:
      - "$novo/Caddyfile:/etc/caddy/Caddyfile:ro"
      - "$novo/sites:/etc/caddy/sites:ro"
EOF
}

preparar_borda() {
    local dir="$RAIZ/borda" nome
    log "Caddy em $dir"

    # O compose exige as duas redes, mesmo em uma VM que só tem um dos ambientes.
    for nome in homologacao piloto; do
        docker network inspect "poc23-borda-$nome" &>/dev/null || docker network create "poc23-borda-$nome" >/dev/null
    done

    install -d -m 750 -o "$USUARIO_DEPLOY" -g "$USUARIO_DEPLOY" "$dir"
    copiar_se_ausente "$REPO/infra/.env.borda.example" "$dir/.env"
    if ! grep -q '^ACME_EMAIL=.' "$dir/.env"; then
        printf '\nPreencha %s e rode este script de novo para subir o Caddy.\n' "$dir/.env"
        return 0
    fi

    # A configuração nova passa pelo caddy validate antes de tocar nos arquivos em uso: se for inválida, nada
    # muda, e o Caddy no ar continua voltando com a configuração anterior se reiniciar. A validação roda num
    # container avulso, com as variáveis do .env, então funciona também com o Caddy parado.
    local novo
    novo=$(mktemp -d "$dir/.validacao.XXXXXX")
    # shellcheck disable=SC2064 # Expande agora de propósito: $novo é local.
    trap "rm -rf '$novo'" EXIT
    montar_config_do_caddy "$novo" "$@"
    docker compose --project-directory "$dir" --file "$novo/docker-compose.borda.yml" --file "$novo/validacao.yml" \
        run --rm --no-deps -T caddy caddy validate --config /etc/caddy/Caddyfile ||
        falhar "a configuração nova do Caddy não passou no caddy validate (erro acima) e não foi instalada; o \
Caddy segue com a anterior. Corrija infra/Caddyfile, infra/sites/ ou $dir/.env e rode este script de novo."

    # A pasta continua a mesma: o container do Caddy fica montado nela, e uma pasta recriada deixaria o
    # container vendo a antiga, vazia, e o reload abaixo tiraria todos os sites do ar. Só os arquivos
    # são trocados, o que também tira o site de um ambiente que saiu desta VM.
    install -d -m 750 -o "$USUARIO_DEPLOY" -g "$USUARIO_DEPLOY" "$dir/sites"
    rm -f "$dir/sites/"*.caddy
    for nome in "$@"; do
        install -m 640 -o "$USUARIO_DEPLOY" -g "$USUARIO_DEPLOY" "$novo/sites/$nome.caddy" "$dir/sites/"
    done
    # Com cp o arquivo mantém o inode, então o container segue enxergando o Caddyfile montado.
    cp "$novo/Caddyfile" "$novo/docker-compose.borda.yml" "$dir/"
    chown "$USUARIO_DEPLOY:$USUARIO_DEPLOY" "$dir/Caddyfile" "$dir/docker-compose.borda.yml"
    rm -rf "$novo"
    trap - EXIT

    local compose=(docker compose --project-directory "$dir" --file "$dir/docker-compose.borda.yml")
    "${compose[@]}" up -d --wait
    "${compose[@]}" exec -T caddy caddy reload --config /etc/caddy/Caddyfile
}

main() {
    local chave_publica=
    if [[ "${1:-}" == --chave-deploy ]]; then
        chave_publica=${2:-}
        shift 2 || true
        [[ -r "$chave_publica" ]] || falhar "não consegui ler a chave de deploy '$chave_publica'."
    fi
    [[ $# -ge 1 ]] || falhar "uso: sudo $0 [--chave-deploy <arquivo.pub>] <ambiente> [ambiente...]"

    local ambiente
    for ambiente in "$@"; do
        case "$ambiente" in
            homologacao | piloto) ;;
            *) falhar "ambiente inválido: '$ambiente'. Use homologacao ou piloto." ;;
        esac
    done

    conferir_requisitos
    # Sem nenhuma chave, a pipeline não conseguiria entrar na VM.
    [[ -n "$chave_publica" ]] || deploy_ja_tem_chave ||
        falhar "o usuário $USUARIO_DEPLOY ainda não tem chave autorizada. No primeiro provisionamento, use --chave-deploy <arquivo.pub>."
    export DEBIAN_FRONTEND=noninteractive
    timedatectl set-timezone "$FUSO"

    instalar_docker
    configurar_logs_docker
    criar_usuario_deploy "$chave_publica"
    endurecer_ssh
    configurar_firewall
    ativar_atualizacoes_de_seguranca

    install -d -m 755 "$RAIZ"
    instalar_timers_de_backup
    for ambiente in "$@"; do
        preparar_ambiente "$ambiente"
    done
    preparar_borda "$@"

    log "Pronto. Próximos passos em docs/operacao/hospedagem.md"
}

main "$@"
