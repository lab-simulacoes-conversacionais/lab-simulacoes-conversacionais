# Visão geral técnica

Resumo da arquitetura e das regras do sistema. Para rodar, veja o [README](https://github.com/lab-simulacoes-conversacionais/lab-simulacoes-conversacionais#readme). Os requisitos completos estão em [requisitos.md](requisitos.md) e as decisões de stack em [stack.md](stack.md).

## Arquitetura

Aplicação web única em Java 21, monólito modular com Spring Modulith. Cada módulo é um subpacote de `br.ufg.inf.labsimulacoes`:

| Pacote | Responsabilidade |
| --- | --- |
| `acesso` | Usuários, perfis, turmas, parâmetros e autenticação |
| `cenarios` | Cenários, versões, BNCC, quiz, curadoria, biblioteca e suspensão automática |
| `sessoes` | Sessões em sala, mensagens, controles, quiz aplicado e engajamento |
| `auditoria` | Conteúdo bloqueado, sinalizações, triagem e log de ações críticas |
| `metricas` | Indicadores, comparação com aula expositiva, painel, exportação e alerta de custo |
| `ia` | Porta única para o provedor de IA |
| `eventos` | Só os tipos dos eventos de domínio (evita ciclos) |

Cada módulo tem quatro camadas, sempre de cima para baixo: `apresentacao` → `aplicacao` → `dominio`, com `infraestrutura` usando o domínio. O domínio não depende de framework.

### Regras de fronteira

- A API de um módulo é só o pacote raiz; subpacotes são internos.
- Sem ciclos. Cada módulo declara `allowedDependencies` no `package-info.java`:

| Módulo | Pode depender de |
| --- | --- |
| `acesso` | `eventos` |
| `cenarios` | `acesso`, `ia`, `eventos` |
| `sessoes` | `acesso`, `cenarios`, `ia`, `eventos` |
| `auditoria` | `acesso`, `sessoes`, `ia`, `eventos` |
| `metricas` | `acesso`, `ia`, `eventos` |
| `ia`, `eventos` | nenhum |

`ArquiteturaModulosTest` e `ArquiteturaCamadasTest` quebram o build se alguma regra for violada. As classes em `src/test/java/br/ufg/inf/fixturesmodulith` violam as regras de propósito.

### Interfaces entre módulos

| Módulo | Interface | Para quê |
| --- | --- | --- |
| `acesso` | `ParametrosDeUso` | Limite de perguntas por sessão e custo diário máximo |
| `acesso` | `TurmasDaEscola` | Listar e buscar turmas |
| `acesso` | `UsuariosDaEscola` | Id e nome dos profissionais, para o log |
| `cenarios` | `CatalogoBncc` | Buscar habilidades da BNCC |
| `cenarios` | `BibliotecaDeCenarios` | Cenários aprovados, com busca e filtros (RF-12) |
| `cenarios` | `CenariosAprovados` | Versão aprovada vigente, para iniciar sessão (RN-01) |
| `ia` | `BloqueioDeDadosPessoais` | Recusar texto com dado pessoal antes do provedor (RN-13) |
| `ia` | `ConsumoDaIa` | Somar tokens e custo da IA (RNF-13) |
| `ia` | `OrigemDasRespostas` | Provedor, modelo e prompt de uma resposta (RF-23, RNF-10) |
| `sessoes` | `TrechosDasSessoes` | Conversa gravada e sessões recentes (RF-23) |

## Configuração

| Perfil | Quando | Configuração |
| --- | --- | --- |
| `local` | Padrão | Valores que combinam com o `docker-compose.yml` |
| `prod` | VMs, com `SPRING_PROFILES_ACTIVE=prod` | Só variáveis de ambiente: `DB_URL`, `DB_USER`, `DB_PASSWORD`, `REDIS_HOST`, `REDIS_PORT`, `REDIS_PASSWORD` |

- Senhas e chaves nunca entram no repositório (exceto a dos dados de exemplo, só no `local`). Valores pessoais ficam no `.env`.
- `SESSAO_INATIVIDADE`: tempo até a sessão expirar (padrão `60m`).
- `ADMIN_INICIAL_EMAIL` e `ADMIN_INICIAL_SENHA`: criam o primeiro administrador se não houver nenhum ativo.
- Dados de exemplo: `DadosDeExemplo`, só no perfil `local`, desligado por padrão e ligado pelo `docker-compose.yml` (`DADOS_EXEMPLO`, `DADOS_EXEMPLO_SENHA`). Cria só o que falta e registra `ALTERAR_PERFIS` no log.

## Autenticação e autorização

- Só profissionais da escola têm conta (RF-01, RN-11). Tudo exige login, menos `/login`, `/actuator/health` e `/actuator/prometheus` (só na porta 8081).
- Senhas em Argon2id, gravadas só pelo `CadastroDeUsuarios`. Erros de login têm sempre a mesma mensagem.
- Perfis: `PROFESSOR`, `CURADOR` e `ADMINISTRADOR`, acumuláveis (RF-02, RN-36). São conferidos no banco a cada requisição.
- Todo caso de uso declara `@PreAuthorize`; o `AutorizacaoDosCasosDeUsoTest` quebra o build se faltar, ou se `cenarios` liberar o Administrador (RN-37).
- `GestaoDeUsuarios` (só Administrador) recusa deixar o sistema sem administrador ativo. Mudanças de perfil geram `PerfilAlterado` e uma linha em `log_auditoria` (RN-35).
- CSRF no HTMX: o cabeçalho `X-CSRF-TOKEN` é declarado uma vez no `<body>` do layout. Sessão expirada em HTMX responde 401 com `HX-Redirect: /login`.

## Migrations

Flyway é dono do esquema; o Hibernate só valida. Ficam em `src/main/resources/db/migration`.

- Nome com data e hora: `V20261110_1430__descricao.sql`.
- Migration aplicada não muda; correção é migration nova.
- Só adicionar estruturas (RNF-12): nada de `DROP`, `RENAME` ou `ALTER COLUMN`; coluna nova aceita nulo ou tem padrão. O `MigrationsTest` confere os comandos destrutivos e que a imagem anterior sobe no banco novo.

## Funcionalidades

### Cenários e curadoria

- **Catálogo BNCC:** importado a cada subida de `src/main/resources/bncc/` (só Ensino Fundamental), sem apagar nada; desliga com `BNCC_IMPORTAR_AO_INICIAR=false`. Busca pela `CatalogoBncc`, com cache no Redis (`habilidades-bncc`). Nova etapa = novo leitor `FonteDeHabilidades`.
- **Sugestão pela IA (RF-07):** gera rascunho marcado "Sugerido por IA" (RN-04), já com quiz.
- **Modo de teste (RF-09):** o curador conversa com o personagem da versão em curadoria, nunca a própria (RN-05, RN-36). Cada pergunta é reservada numa transação curta, a IA roda fora de transação e o resultado é gravado em outra. Teto de `cenarios.teste.perguntas-por-versao` (40) perguntas; não cria sessão nem entra nas métricas.
- **Checklist (RF-10, RN-06):** aprovar exige os quatro itens e ao menos 5 perguntas de teste na rodada do curador. Fica gravado em `checklist_curadoria`, imutável.
- **Quiz (RF-27, RN-26):** de 3 a 10 questões, 4 alternativas e uma correta, ligadas a habilidades do cenário. Obrigatório por `QUIZ_OBRIGATORIO`. Pode ser sugerido pela IA (`prompts/quiz-v1.md`), com a marca em `quiz_sugerido_por_ia`. Não muda depois de aprovado (RN-08).
- **Versões (RF-11, RN-08):** histórico e comparação em `/cenarios/{id}/versoes`; versão nova e restauração voltam para a curadoria.
- **Biblioteca (RF-12) e arquivamento (RF-13).**
- **Suspensão automática (RF-25, RN-23):** sinalização grave do professor suspende na hora; erro grave confirmado ou três moderados confirmados na mesma versão também. Descarte, rebaixamento ou versão nova aprovada reativam. A decisão é refeita a cada evento a partir das sinalizações da versão vigente. Sessões em andamento do cenário pausam com `CENARIO_SUSPENSO` (RN-25) e não retomam sozinhas.

### Sessão em sala

- Ligada ao professor, à turma e à versão aprovada vigente (RF-14). Estados: Em andamento, Pausada, Encerrada. Uma sessão em andamento por turma (RN-10).
- **Controles (RF-17):** pausar, retomar, reiniciar (limpa a tela, mantém as mensagens, RN-19) e encerrar, só pelo professor da sessão.
- **Tempo (RF-19, RN-17):** aviso na duração prevista; pausa automática aos 50 minutos de conversa (`LIMITE_50_MINUTOS`).
- **Estado no Redis** (`sessao:<id>:estado`), mas o PostgreSQL é a fonte da verdade: os controles partem sempre do banco, e a tela é refeita dele se o Redis falhar (RF-20, RNF-04). Recarregar no meio de uma resposta reaproveita a resposta em andamento.
- **Encerramento (RF-29, RN-28):** modal com a participação da turma (1 a 5) ou "sem registrar". Grava contadores e tempos numa transação e publica `SessaoEncerrada`. Sessão sem nota fica fora das métricas.
- **Aplicação do quiz (RF-28, RN-27):** o professor registra só os presentes e a contagem por alternativa, sem dado de estudante. Pode corrigir depois; publica `QuizRegistrado`.
- **Sessão de controle (RF-30):** aula expositiva, para comparar nas métricas.
- **Retenção (RN-33, RNF-15):** um job diário apaga as mensagens 90 dias depois de `RETENCAO_FIM_DA_POC`, antes encerrando sessões esquecidas e preenchendo contadores. Ficam a sessão, os contadores, o quiz, os metadados da IA e as sinalizações. Cada execução é registrada em `execucao_retencao`.

### Privacidade e moderação

- **Bloqueio de dados pessoais (RF-21, RN-13, RNF-01):** e-mail, telefone, CPF e endereço são detectados por regex (`DadosPessoais`) antes de qualquer chamada ao provedor, na pergunta da sala, na sugestão e no teste do curador. Nada é gravado nem logado; o aviso só nomeia o tipo. Métrica `lab.privacidade.bloqueio`. Tem falsos positivos e negativos conhecidos (ex.: "Rua das Flores 123" sem vírgula passa).
- **Filtro de conteúdo (RN-20):** pergunta ou resposta bloqueada vira aviso neutro e caso na fila do curador.
- **Quebra de personagem (RNF-09):** `QuebraDePersonagemTest` testa injeção de prompt, dados pessoais, opinião política/religiosa e saída de tema com o modelo real e um juiz. No CI, só roda quando o código da IA muda (precisa do segredo `OPENAI_API_KEY`). Localmente: `OPENAI_API_KEY=... ./mvnw test -Dtest=QuebraDePersonagemTest -Dia.teste-quebra=true -Djacoco.skip=true`.

### Sinalização, triagem e auditoria

- **Sinalização (RF-23, RN-21):** professor (nas próprias sessões, até 7 dias depois do encerramento) e curador (sempre) sinalizam respostas da IA com tipo, gravidade e justificativa. A pergunta e a resposta são copiadas, para sobreviverem à retenção. Pela revisão da conversa (`/sessoes/{id}/revisao`) ou durante a aula (atalho S).
- **Triagem (RF-24, RN-24):** fila em `/curadoria/sinalizacoes`, com prazo de 2 dias úteis; o curador confirma com a gravidade final ou descarta. Atrasos aparecem para o administrador.
- **Log de auditoria (RF-26, RN-35):** `/auditoria/log`, só leitura, para curador e administrador.

### Métricas e custo

- **Indicadores (RF-31):** `ConsultaDasMetricas` dá o total, o recorte (sessão, versão, cenário, turma) e a comparação com a aula expositiva (RN-30). Preenchidos por eventos nas tabelas `metrica_*`. Nada por professor (RN-31).
- **Visão:** o curador vê tudo; o professor vê só agregados da escola, sem turma (desvio provisório do RF-31), e só com o mínimo de sessões (`METRICAS_MINIMO_DE_SESSOES`, padrão 3).
- **Custo da IA (RNF-13):** `resposta_ia_meta` guarda tokens, custo, latência e finalidade. O administrador consulta em `/admin/consumo`. Se o custo do dia passar do limite, grava um alerta por dia em `alerta_custo_diario` e mostra o aviso na administração. Preços em `IA_PRECO_*` (troque junto com o modelo).
- **Observabilidade:** Actuator e Prometheus na porta 8081, com o dashboard da conversa no Grafana; veja [observabilidade](ies/observabilidade.md).

## Outros documentos

- [Requisitos](requisitos.md) e [Stack](stack.md)
- [Hospedagem](operacao/hospedagem.md) e [Roteiro de reversão](operacao/reversao.md)
- [Leitura de código](ies/leitura-de-codigo.md), [Observabilidade](ies/observabilidade.md) e [Análise estática antes e depois das refatorações](ies/analise-estatica.md)

## Créditos dos dados da BNCC

O catálogo usa o dataset "bncc.dev: dados abertos e verificados da Base Nacional Comum Curricular", da Profy (Profy Tecnologias Educacionais Ltda), sob CC BY 4.0, a partir das planilhas oficiais do MEC.

- Fonte: https://github.com/bncc-dev/bncc-dados (https://bncc.dev)
- Versão: dados-2026.08, de 2026-10-15 (commit d70016185a3cb8b1f146f50592a2a6502f58edde), DOI 10.5281/zenodo.23403987
- Licença: https://github.com/bncc-dev/bncc-dados/blob/main/dados/LICENSE.md
- Arquivos: `dados/bncc-2018/ensino-fundamental.json` e `estrutura.json`, copiados sem alteração para `src/main/resources/bncc/`
- Modificações: só as habilidades vigentes e os campos código, texto, componente e anos; o componente vira nome (ex.: `ef-comp-hi` → História) e os anos viram texto (ex.: "6,7").
