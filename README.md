# lab-simulacoes-conversacionais

POC 2.3: Laboratório de Simulações Conversacionais. O professor conduz, na tela projetada, uma conversa da turma com um personagem simulado por IA.

A documentação técnica (arquitetura, módulos, regras e funcionalidades) está em [docs/visao-geral.md](docs/visao-geral.md).

## Como rodar

Pré-requisito: **Docker** com Docker Compose.

```
docker compose up --build
```

A aplicação fica em <http://localhost:8080> (saúde em <http://localhost:8080/actuator/health>).

O Prometheus fica em <http://127.0.0.1:9090> e o Grafana em <http://127.0.0.1:3000> (usuário `admin`, senha `lab_local`), já com o dashboard da conversa ([observabilidade](docs/ies/observabilidade.md)).

- Parar: `docker compose down`
- Parar e apagar o banco: `docker compose down -v`
- Porta em uso: copie `.env.example` para `.env` e troque o valor.

### Dados de exemplo

No Docker, a aplicação cria usuários e turmas de exemplo ao subir. Todos usam a senha `lab-local-2026`:

| E-mail | Perfis |
| --- | --- |
| `admin@lab.local` | Administrador |
| `professora@lab.local` | Professor |
| `professor@lab.local` | Professor |
| `curadora@lab.local` | Curador |
| `professor.curador@lab.local` | Professor e Curador |

Fora do Docker, ligue com `DADOS_EXEMPLO=true`. Os dados só existem no perfil `local`.

### Fora do Docker

Precisa do **JDK 21** com `JAVA_HOME` configurado e do Docker rodando (para o banco, o Redis e os testes).

| Ação | Linux/macOS/Git Bash | Windows (PowerShell) |
| --- | --- | --- |
| Subir o PostgreSQL e o Redis | `docker compose up -d postgres redis` | `docker compose up -d postgres redis` |
| Subir a aplicação | `./mvnw spring-boot:run` | `.\mvnw.cmd spring-boot:run` |
| Compilar e rodar os testes | `./mvnw verify` | `.\mvnw.cmd verify` |
