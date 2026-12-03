# lab-simulacoes-conversacionais

POC 2.3: Laboratório de Simulações Conversacionais. O professor conduz, na tela projetada, uma conversa da turma com um personagem simulado por IA.

Aplicação web única em Java, organizada como monólito modular com Spring Modulith.

## Como rodar localmente

Pré-requisito: **Docker** com Docker Compose. Para subir tudo, incluindo o PostgreSQL e o Redis:

```
docker compose up --build
```

A aplicação aplica as migrations ao iniciar e fica em <http://localhost:8080>. Sem login, as rotas levam para a tela de entrada em `/login`. Depois de entrar, a página inicial (`/`) mostra os atalhos conforme o perfil de quem acessou (RF-01, RF-02). Para conferir se ela está conectada ao banco e ao Redis, acesse <http://localhost:8080/actuator/health>, que não exige login.

Para parar, use `docker compose down`. Para apagar também os dados do banco, use `docker compose down -v`. Se alguma porta já estiver em uso, copie `.env.example` para `.env` e troque o valor.

### Dados de exemplo

Com `docker compose up`, a aplicação cria ao subir usuários e turmas de exemplo, para testar sem cadastrar nada antes. Fora do Docker, ligue com `DADOS_EXEMPLO=true` (por exemplo, `DADOS_EXEMPLO=true ./mvnw spring-boot:run`). Todos usam a senha `lab-local-2026`:

| E-mail | Perfis |
| --- | --- |
| `admin@lab.local` | Administrador |
| `professora@lab.local` | Professor |
| `professor@lab.local` | Professor |
| `curadora@lab.local` | Curador |
| `professor.curador@lab.local` | Professor e Curador (não aprova o que criou, RN-36) |

As turmas são da "Escola de Exemplo": 6º ano A (matutino), 8º ano A (matutino), 8º ano B (vespertino) e 9º ano A (vespertino).

- **Só o que falta:** cada subida cria só os usuários e as turmas que ainda não existem, pelo e-mail e pela identificação da turma. O que você alterar não é desfeito. Para voltar ao começo, apague o banco com `docker compose down -v`.
- **Só na máquina de cada pessoa:** o `DadosDeExemplo` existe só no perfil `local`, nunca roda no `prod` e vem desligado por padrão. Só o `docker-compose.yml` o liga. Assim, uma VM que suba sem `SPRING_PROFILES_ACTIVE=prod` cai no perfil `local`, mas não ganha um administrador com senha conhecida. A senha é conhecida de todos e não protege nada; por isso é a única que fica no repositório.
- **Como mudar:** `DADOS_EXEMPLO` liga (`true`) ou desliga (`false`) a criação, e `DADOS_EXEMPLO_SENHA` troca a senha dos usuários criados daí em diante. No Docker, o padrão é `true`; fora dele, `false`. Os testes desligam os dados de exemplo e criam os próprios.
- **Log:** cada usuário criado gera uma linha `ALTERAR_PERFIS` no log de auditoria, como no cadastro pelo administrador (RN-35).

### Desenvolvendo fora do Docker

Também é preciso ter o **JDK 21** com `JAVA_HOME` configurado. Não é preciso instalar o Maven, porque o projeto traz o Maven Wrapper. Os testes usam Testcontainers, então o Docker precisa estar rodando.

| Ação | Linux/macOS/Git Bash | Windows (PowerShell) |
| --- | --- | --- |
| Subir só o PostgreSQL e o Redis | `docker compose up -d postgres redis` | `docker compose up -d postgres redis` |
| Subir a aplicação | `./mvnw spring-boot:run` | `.\mvnw.cmd spring-boot:run` |
| Compilar e rodar os testes | `./mvnw verify` | `.\mvnw.cmd verify` |

## Perfis de configuração

| Perfil | Quando usar | Configuração |
| --- | --- | --- |
| `local` | Padrão, quando nenhum perfil é informado | Valores padrão que combinam com o `docker-compose.yml` |
| `prod` | Nas VMs de homologação e do piloto, com `SPRING_PROFILES_ACTIVE=prod` | Só variáveis de ambiente, sem valores padrão: `DB_URL`, `DB_USER`, `DB_PASSWORD`, `REDIS_HOST`, `REDIS_PORT` e `REDIS_PASSWORD` |

Senhas e chaves nunca entram no repositório. A exceção é a senha dos [dados de exemplo](#dados-de-exemplo), que só valem no perfil `local`. Valores pessoais ficam no `.env`, que o Git ignora.

A variável `SESSAO_INATIVIDADE` vale nos dois perfis e define o tempo sem atividade até a sessão expirar. O padrão é `60m`, maior que uma hora-aula, e a menor unidade é o minuto.

## Autenticação

Só profissionais da escola têm conta (RF-01, RN-11). Todas as rotas exigem login, menos a tela de login, `/actuator/health` e, só pela porta de gerenciamento (8081), que nenhum compose publica, `/actuator/prometheus` ([observabilidade](docs/ies/observabilidade.md)).

- **Formulário de login:** `POST /login` com os campos `email`, `senha` e `_csrf`. A tela de entrada é a `login.html`, com o visual do protótipo; o campo CSRF é incluído pelo Thymeleaf. A saída é `POST /logout`, também com o token CSRF, pelo botão **Sair** do cabeçalho.
- **Senhas:** novos usuários são criados pelo `CadastroDeUsuarios`, que grava só o hash em Argon2id. Nunca grave em `usuario.senha_hash` por outro caminho.
- **Mensagem de erro:** e-mail sem conta, usuário inativo e senha errada recebem a mesma resposta, para a tela não revelar quais contas existem.

### Perfis e autorização

Os perfis são `PROFESSOR`, `CURADOR` e `ADMINISTRADOR`, e um usuário pode acumular mais de um (RF-02, RN-36). O perfil é verificado em cada caso de uso, com `@PreAuthorize`:

```java
@PreAuthorize("hasAnyRole('PROFESSOR', 'CURADOR')")
public Cenario criar(...) { ... }
```

O `AutorizacaoDosCasosDeUsoTest` falha o build se um método público de um `@Service` público em `aplicacao` não declarar `@PreAuthorize`, no método ou na classe, ou se um caso de uso de `cenarios` liberar o perfil Administrador (RN-37). Só o `CadastroDeUsuarios` fica de fora, porque não é um caso de uso.

- **Gestão de usuários:** a `GestaoDeUsuarios` é exclusiva do Administrador e permite listar, buscar, cadastrar, ativar, desativar e atribuir perfis (RF-03). O sistema recusa a operação que deixaria o sistema sem nenhum administrador ativo.
- **Quem já está logado:** os perfis são conferidos no banco a cada requisição. Uma mudança vale na requisição seguinte, e o usuário desativado perde a sessão.
- **Log de auditoria:** cadastrar um usuário ou alterar seus perfis publica o evento `PerfilAlterado`, e a Auditoria grava uma linha em `log_auditoria` com o autor, a data e os perfis antes e depois (RN-35). A gravação acontece logo depois da transação, em outra thread.

### Primeiro administrador

Só um administrador cadastra usuários, então o primeiro é criado ao subir, a partir de `ADMIN_INICIAL_EMAIL` e `ADMIN_INICIAL_SENHA`, que valem nos dois perfis. No perfil `local`, os [dados de exemplo](#dados-de-exemplo) já trazem o `admin@lab.local`. Se já houver um administrador ativo, as variáveis são ignoradas e podem ser removidas. Sem elas, a aplicação sobe normalmente, sem administrador, e registra um aviso.

### CSRF nas requisições HTMX

Todo envio que não seja `GET` precisa do token CSRF, e o HTMX o envia pelo cabeçalho `X-CSRF-TOKEN`. Basta declarar o cabeçalho uma vez no `<body>` do layout, que todos os elementos da página herdam:

```html
<body th:hx-headers='|{"X-CSRF-TOKEN": "${_csrf.token}"}|'>
```

Se a sessão tiver expirado, a requisição HTMX recebe 401 com `HX-Redirect: /login`, e o navegador vai para a tela de login em vez de colocá-la dentro do fragmento.

## Migrations

O esquema do banco é só do Flyway: o Hibernate apenas confere (`ddl-auto=validate`). As migrations ficam em `src/main/resources/db/migration`.

- **Nome:** data e hora no formato `V20261110_1430__descricao.sql`, para que duas branches nunca criem o mesmo número.
- **Migration aplicada não muda:** para corrigir algo, crie uma migration nova.
- **Só adicionar estruturas:** a imagem anterior precisa continuar funcionando no mesmo banco, para que a reversão seja só trocar a tag da imagem (RNF-12). Nada de `DROP`, `RENAME` ou `ALTER COLUMN`. Coluna nova em tabela existente precisa aceitar nulo ou ter valor padrão, porque a imagem anterior não vai preenchê-la.

O `MigrationsTest` falha o build se encontrar um comando destrutivo e confere que a imagem anterior sobe em um banco com migrations mais novas. A regra de coluna nova não é verificada automaticamente, então vale conferir na revisão.

## Módulos

Cada módulo é um subpacote direto de `br.ufg.inf.labsimulacoes`:

| Pacote | Módulo | Responsabilidade |
| --- | --- | --- |
| `acesso` | Acesso | Usuários, perfis, turmas, parâmetros e autenticação |
| `cenarios` | Cenários | Cenários, versões, catálogo da BNCC, quiz, curadoria, biblioteca e suspensão automática |
| `sessoes` | Sessões | Sessões em sala, mensagens, controles, aplicação do quiz e engajamento |
| `auditoria` | Auditoria | Conteúdo bloqueado, sinalizações, triagem e log de ações críticas |
| `metricas` | Métricas | Indicadores, comparação com sessões de controle, painel, exportação e alerta de custo diário da IA |
| `ia` | Adaptador de IA | Porta única para o provedor de IA |

O pacote `eventos`, no mesmo nível, guarda só os tipos dos eventos de domínio. Ele não é um módulo de negócio, mas existe para que dois módulos possam publicar e escutar eventos um do outro sem formar um ciclo.

Dentro de cada módulo, o código fica em quatro camadas, e a dependência vai sempre de cima para baixo:

| Subpacote | Camada | Conteúdo |
| --- | --- | --- |
| `apresentacao` | Apresentação | Telas, fragmentos HTML, formulários e streaming |
| `aplicacao` | Aplicação | Casos de uso, transações e verificação de perfil |
| `dominio` | Domínio | Entidades, estados e regras de negócio, sem dependência de framework |
| `infraestrutura` | Infraestrutura | Repositórios, cache, chamadas externas e tarefas agendadas |

O que um módulo oferece aos outros fica em interfaces no pacote raiz, implementadas na camada de aplicação:

| Módulo | Interface | Para quê |
| --- | --- | --- |
| `acesso` | `ParametrosDeUso` | Ler o limite de perguntas por sessão e o custo diário máximo |
| `acesso` | `TurmasDaEscola` | Listar e buscar turmas, só para leitura, com qualquer perfil autenticado |
| `acesso` | `UsuariosDaEscola` | Listar o id e o nome dos profissionais, inclusive os desativados, para o log mostrar quem fez cada ação (RF-26), com perfil Curador ou Administrador |
| `cenarios` | `CatalogoBncc` | Buscar habilidades da BNCC, com qualquer perfil autenticado |
| `cenarios` | `BibliotecaDeCenarios` | Listar, em páginas de até 100, os cenários aprovados da escola, com busca por tema e filtros combináveis por componente, ano e habilidade BNCC (RF-12), com perfil Professor ou Curador |
| `cenarios` | `CenariosAprovados` | Ler a versão aprovada vigente de um cenário para iniciar sessão (RN-01), com perfil Professor ou Curador |
| `ia` | `BloqueioDeDadosPessoais` | Recusar, antes de qualquer chamada ao provedor, um texto digitado com e-mail, telefone, CPF ou endereço (RN-13), com perfil Professor ou Curador |
| `ia` | `ConsumoDaIa` | Somar o consumo da IA (respostas, tokens, custo e respostas sem custo) num intervalo ou de uma sessão (RNF-13), sem conferir perfil, porque a conferência agendada roda sem login |
| `ia` | `OrigemDasRespostas` | Ler o provedor, o modelo e a versão do prompt de uma resposta gravada, para a sinalização copiar (RF-23, RNF-10), com perfil Professor ou Curador |
| `sessoes` | `TrechosDasSessoes` | Ler a conversa gravada, cada resposta com a pergunta que a originou e as sessões recentes de um professor (RF-23), com perfil Professor ou Curador; não confere de quem é a sessão, o que fica com quem chama |

### Catálogo da BNCC

As habilidades da BNCC ficam na tabela `habilidade_bncc` e vêm dos arquivos em `src/main/resources/bncc/` (ver [Créditos dos dados da BNCC](#créditos-dos-dados-da-bncc)). Por enquanto, só o Ensino Fundamental é importado.

- **Importação:** roda a cada subida da aplicação. Ela grava pelo código, sem duplicar, só atualiza o que mudou e nunca apaga uma habilidade, porque as versões de cenário apontam para elas. Só entram as habilidades vigentes, e o log mostra quantas foram inseridas, atualizadas, mantidas e ignoradas. Se um arquivo tiver problema, como um componente que o `estrutura.json` não conhece, nada é gravado e a aplicação não sobe.
- **Desligar na subida:** defina `BNCC_IMPORTAR_AO_INICIAR=false` (propriedade `bncc.importar-ao-iniciar`). Os testes já rodam assim e importam o arquivo quando precisam.
- **Busca:** pela `CatalogoBncc`, com filtros opcionais por código, trecho da descrição, etapa, ano e componente, em ordem de código e com até 50 resultados por padrão (`bncc.busca.limite-padrao`). O ano 7 também encontra as habilidades do bloco 6º e 7º, como EF67LP08.
- **Cache:** cada busca fica no Redis (cache `habilidades-bncc`), com a chave formada pelos filtros normalizados. A importação limpa o cache inteiro depois que a gravação é confirmada. A validade de 24 horas (`bncc.cache.validade`) é só uma garantia a mais.
- **Outra etapa:** basta criar um novo leitor que implemente `FonteDeHabilidades` na infraestrutura de `cenarios`. A importação junta as habilidades de todos os leitores.

### Sugestão de cenário pela IA

No editor de cenário novo, "Sugerir com IA" abre o pedido de sugestão (RF-07): tema, componente, ano e habilidades BNCC, com a mesma busca do editor. `POST /cenarios/sugestao` chama a `SugestaoDeCenarios`, e o rascunho sugerido abre no editor com a marca "Sugerido por IA" (RN-04), que também aparece em "Meus cenários" e na fila do curador, com um lembrete para conferir os fatos com as fontes. Um pedido recusado (incompleto, fora do catálogo, acima do limite de pedidos ou com falha da IA) volta ao editor com o diálogo aberto e preenchido. Sem JavaScript, o link abre `/cenarios/novo?sugerir=true`, com o diálogo já aberto.

### Modo de teste do cenário

Antes de aprovar, o curador conversa com o personagem da versão em curadoria (RF-09), pelo mesmo adaptador e pelo mesmo montador de prompt da sala.

- **Tela:** a seção "Modo teste" da fila do curador (`/curadoria`) mostra a conversa da rodada e o contador "n/5 perguntas mínimas", que conta como o RN-06. A pergunta vai por `POST /curadoria/{id}/teste` (HTMX), e a seção volta inteira, com a resposta já moderada. Pergunta ou resposta bloqueada aparece só como aviso neutro. O autor vê a seção, mas não testa. `TesteDoCenario.rodada(cenarioId)` lê a rodada para a tela, sem travar nem gravar nada.
- **Caso de uso:** `TesteDoCenario.perguntar(cenarioId, texto)`, só com o perfil Curador. Só se testa a versão Em curadoria, e o autor do cenário ou da versão nunca testa a própria, mesmo tendo o perfil Curador (RN-05, RN-36). Devolve a `PerguntaDeTeste` com o resultado e a resposta inteira. A pergunta tem no máximo 1000 caracteres, depois de tirar os espaços das pontas, o mesmo limite do campo da pergunta na sala.
- **Reserva antes da IA:** cada pergunta passa por três passos, e nenhuma chamada à IA fica dentro de transação.
  1. Numa transação curta, com o cenário travado, o caso de uso confere a versão, o autor e o teto e grava a pergunta como `PENDENTE` na rodada em aberto.
  2. Fora de transação, modera a pergunta, gera a resposta inteira e modera a resposta.
  3. Noutra transação curta, grava o resultado na mesma linha: `CONCLUIDA`, `PERGUNTA_BLOQUEADA`, `RESPOSTA_BLOQUEADA` ou `FALHA`.

  Com a trava, pedidos ao mesmo tempo nunca passam do teto. Uma resposta já gerada fica sempre ligada à pergunta, também quando a moderação falha depois: o `resposta_ia_meta_id` é único, e nenhum consumo da IA fica sem a pergunta que o gerou.
- **Filtro (RN-20):** se a pergunta for bloqueada, ela não chega ao modelo. Se a resposta for bloqueada, ela não volta nem é guardada. Nos dois casos, a pergunta fica com a situação, e a tela mostra o aviso neutro no lugar da resposta. Não abre caso na fila do curador nem publica evento.
- **Não é sessão de turma:** o teste não cria sessão nem mensagem, não usa o Redis da sessão e não publica evento nenhum. Grava só em `pergunta_de_teste`, então não entra nas métricas. O consumo fica em `resposta_ia_meta`, apontado pela pergunta, como na sala (RNF-10, RNF-13).
- **Duas contagens da rodada em aberto:**
  - **Teto (RNF-13):** `PerguntasDeTeste.ocupadas` conta todas as perguntas da rodada do curador, pendentes, concluídas, bloqueadas e com falha, porque qualquer tentativa gasta algo. O teto é `cenarios.teste.perguntas-por-versao` (40 por padrão, no mínimo 5), e passar dele é recusado antes de chamar a IA (`LimiteDoTesteAtingido`).
  - **Checklist (RN-06, #27):** `PerguntasDeTeste.contar(versaoId, curadorId)` conta só as que testaram o personagem: concluídas e de resposta bloqueada. Pendentes, falhas e perguntas bloqueadas não contam. O mínimo é `PerguntasDeTeste.MINIMO_PARA_APROVAR` (5).
- **Pendente presa:** se a aplicação cair entre a reserva e o resultado, a pergunta fica `PENDENTE`. Ela só ocupa a sua vaga do teto até a próxima devolução e não conta para o RN-06.
- **Rodada:** a devolução volta a mesma versão a rascunho, na mesma linha. Por isso o `DevolucaoDeCenario` liga todas as perguntas em aberto da versão à devolução (`devolucao_id`), inclusive as pendentes, e as contagens e o histórico recomeçam na versão reenviada. Uma pergunta pendente fechada pela devolução recebe o resultado depois, mas continua na rodada fechada: o caso de uso responde com `TesteNaoPermitido`, e ela não conta na rodada nova, mesmo que a versão seja reenviada sem edição.
- **Histórico:** o modelo recebe as últimas 20 falas concluídas da rodada do próprio curador, como na sala.
- **Para a tela (#33):** `PerguntasDeTeste.daRodada(versaoId, curadorId)` traz a conversa da rodada, da mais antiga para a mais nova. A resposta só existe na situação `CONCLUIDA`. Com `FalhaNoProvedorDeIa`, a pergunta fica com a situação de falha, ocupando a vaga, e pode ser feita de novo.
- **Retenção:** o RN-33 cobre só as conversas das sessões, então `pergunta_de_teste` não é apagada por nenhum job. Ela guarda só o que o curador digitou e o que o personagem respondeu, sem dado de aluno. Se o PO quiser um prazo, ele entra no job de retenção do RNF-15.

### Checklist de curadoria

A partir da E2, o curador só aprova depois de conferir o checklist e de testar o personagem (RF-10, RN-06).

- **Itens:** fatos conferidos com as fontes, linguagem adequada à faixa etária, objetivos coerentes com a BNCC e limites de assunto respeitados no teste (`ItemDoChecklist`). Todos são obrigatórios.
- **Teste:** pelo menos 5 perguntas na rodada em aberto do próprio curador, pela contagem do modo de teste (`PerguntasDeTeste.contar`). Perguntas de outro curador ou de antes de uma devolução não contam.
- **Regra no domínio:** `Cenario.aprovar(curador, conferencia, momento)` recusa com `AprovacaoIncompleta`, que diz tudo o que falta de uma vez. As regras de quem aprova (RN-05, RN-36) são conferidas antes.
- **Registro:** a aprovação grava em `checklist_curadoria` os itens e quantas perguntas o curador tinha feito, uma linha por versão aprovada. Como a versão aprovada (RN-08), a linha não muda nem é apagada (trigger), e o banco também recusa checklist incompleto.
- **Tela:** a seção "Checklist de revisão" da fila do curador (`/curadoria`), como no protótipo. O aviso ao lado de "Aprovar" diz o que falta ("Faltam 3 perguntas de teste.", "Conclua todo o checklist.", "Revisão completa."), e o botão só fica ativo com tudo feito (`curadoria.js`). É só um adiantamento: o servidor confere de novo e, se faltar algo, volta à fila com o checklist marcado como estava.

### Quiz do cenário (RF-27)

Cada versão do cenário tem um quiz de 3 a 10 questões de múltipla escolha, com 4 alternativas e uma correta, cada uma ligada a uma habilidade da BNCC do cenário (RN-26). O quiz é revisado e aprovado com a versão e, como ela, não muda depois de aprovado (RN-08).

- **Exigência ligada desde a tela do quiz (#53):** `cenarios.quiz.obrigatorio` (variável `QUIZ_OBRIGATORIO`, padrão `true`) decide se o quiz conta no envio à curadoria e na aprovação (`ExigenciaDoQuiz`). Desligada, os cenários seguem o fluxo de antes da E4, e o quiz que vier é gravado e validado do mesmo jeito.
- **Tela:** a etapa 4 do editor, "Perguntas e quiz", tem uma ficha por questão: enunciado, habilidade BNCC (sugerida entre as vinculadas), as alternativas de A a D e a correta marcada. Sem JavaScript aparecem as questões gravadas, ou três em branco; com ele, dá para adicionar e remover questões, de 3 a 10 (`cenario-editor.js`). A questão toda em branco é ignorada.
- **Domínio:** `QuestaoDoQuiz` já nasce completa, mesmo no rascunho: enunciado, habilidade, 4 alternativas preenchidas e sem repetição, e a posição da correta (0 a 3). `QuizDoCenario` aceita até 10 questões desde o rascunho. O que pode faltar no rascunho vira pendência do envio à curadoria: `QUIZ` (menos de 3 questões) e `QUIZ_FORA_DAS_HABILIDADES` (questão ligada a uma habilidade que não está no cenário).
- **Aprovação:** com a exigência ligada, `Cenario.aprovar` confere o conteúdo de novo e recusa com `CenarioIncompleto` a versão que foi à curadoria sem quiz. A fila do curador mostra o que falta e abre a devolução.
- **Banco:** tabelas `questao` (ordem de 1 a 10, enunciado, `habilidade_codigo` com FK para o catálogo) e `alternativa` (ordem de 1 a 4, texto, `correta`). Um índice único parcial impede duas corretas, e um trigger adiado para o fim da transação exige as 4 alternativas e a correta de cada questão. Outro trigger impede mudar o quiz de uma versão aprovada. O mínimo de 3 questões fica só no domínio: um trigger na aprovação faria a imagem anterior deixar de aprovar cenários depois de uma reversão (RNF-12).
- **Cenários aprovados antes da E4:** recebem o quiz em versão nova (RN-26) pela migration `V20261130_1001__quiz_nos_cenarios_aprovados`, que subiu com a #53: cada cenário Aprovado ou Suspenso sem versão nova em curso ganha uma versão em rascunho, cópia da vigente. A vigente continua valendo em sala até a nova ser aprovada.
- **Editor:** o formulário do cenário recebe o quiz em campos indexados (`quiz[0].enunciado`, `quiz[0].habilidade`, `quiz[0].alternativas[0]` a `[3]` e `quiz[0].correta`), e uma questão toda em branco é ignorada. As habilidades do quiz também precisam estar no catálogo. A tela de cadastro do quiz vem com a #53; até lá, o editor devolve as questões já gravadas em campos ocultos, para salvar o rascunho não apagar o quiz, e um envio sem nenhuma questão mantém o quiz gravado (uma aba aberta antes da sugestão do quiz pela IA não o apaga). Uma questão pela metade aparece na lista do que falta mesmo com a exigência desligada, porque o rascunho com ela não é gravado.
- **Comparação de versões (RF-11):** o quiz é um campo da comparação, com uma linha por questão, a habilidade e a correta marcada.

### Sugestão de quiz pela IA (RF-27, #46)

A IA propõe o quiz a partir do rascunho: título, personagem, contexto, componente, ano, objetivos, habilidades BNCC e fontes. O resultado entra no rascunho para o autor revisar e o curador conferir os fatos com as fontes (RN-04).

- **Quando:** sob demanda, no editor de um rascunho salvo e sem quiz ("Sugerir quiz com IA", que envia o formulário do editor com `acao=sugerir-quiz`: o rascunho é salvo com o que foi digitado e só depois vai à IA, pelo caso de uso `SugestaoDeQuizzes`), e junto com a sugestão de cenário (RF-07), que agora sai com o quiz. Na sugestão de cenário, se o quiz falhar, o rascunho é salvo sem ele, e o autor pede depois pelo editor.
- **Recusas antes de chamar a IA:** só o autor pede; a versão precisa estar em rascunho, sem quiz (a sugestão nunca substitui o que o autor escreveu) e com ao menos uma habilidade BNCC. O texto livre do rascunho (título, personagem, contexto e objetivos) passa pelo bloqueio de dados pessoais (RN-13); as fontes ficam de fora, porque são citações com números (ISBN, páginas) que os padrões confundem com telefone ou CPF, e o pedido conta no mesmo limite da sugestão de cenário (`cenarios.sugestao.pedidos-por-janela`, RNF-13).
- **Prompt versionado:** `prompts/quiz-v1.md`, escolhido por `ia.prompt.quiz`. O rascunho vai na mensagem de usuário, porque ainda não passou pela curadoria (RNF-09). O quiz usa o modelo, o teto de tokens e a tarifa da sugestão de cenário (`IA_MODELO_SUGESTAO`), e os metadados ficam com a finalidade `SUGESTAO_DE_QUIZ`.
- **Formato do RN-26:** a IA pode errar, então `QuizDoCenario.sugeridoPelaIa` aproveita só as questões completas (enunciado, 4 alternativas diferentes, a correta) ligadas a uma habilidade do cenário, sem enunciado repetido e até 10. Com menos de 3, nada é gravado e o editor pede para tentar de novo.
- **Marca:** o quiz sugerido fica marcado na tabela `quiz_sugerido_por_ia`, com a referência aos metadados da geração (RNF-10). A marca é do quiz, e não do cenário: um cenário criado do zero mostra "Quiz sugerido por IA" no editor e na revisão do curador. Ela continua com as questões ajustadas e nas versões novas, e sai quando o quiz é apagado. Se os metadados forem apagados um dia, a referência fica vazia (`ON DELETE SET NULL`) e a marca continua; a retenção do RN-33 mantém os metadados. A marca do quiz aprovado não muda (RN-08).

### Versões, biblioteca e arquivamento na tela

- **Histórico e comparação (RF-11):** `GET /cenarios/{id}/versoes` lista as versões da mais nova para a mais antiga, com a vigente marcada, e mostra duas lado a lado, campo a campo: o que saiu aparece riscado em vermelho e o que entrou, sublinhado em verde. Sem escolha, compara a mais nova com a última aprovada antes dela; `?de=1&para=3` escolhe outras. O professor vê o histórico dos próprios cenários (pelo botão "Versões" de Meus cenários) e o curador vê o de todos (RN-37). A fila do curador mostra o mesmo histórico, com a versão em curadoria ao lado da que está em sala.
- **Versão nova e restauração (RN-08):** só o autor, nessa mesma página. `POST /cenarios/{id}/versoes/nova` abre a versão seguinte de um cenário aprovado ou suspenso, e `POST /cenarios/{id}/versoes/{numero}/restaurar` traz de volta uma versão aprovada anterior. As duas abrem em rascunho no editor e passam pela curadoria; a vigente continua em sala até a nova ser aprovada.
- **Filtros da biblioteca (RF-12):** `/biblioteca` aceita `busca`, `componente`, `ano` e `habilidade` na URL, combináveis, e a paginação os mantém. As opções de componente, ano e habilidade vêm de `BibliotecaDeCenarios.filtrosDisponiveis()`, então só aparece o que traz algum cenário.
- **Arquivamento (RF-13):** o curador arquiva pelo detalhe do cenário na biblioteca, depois de confirmar num diálogo. `POST /curadoria/{id}/arquivar` volta à biblioteca com o aviso; o histórico continua guardado (RN-09).

### Sessão em sala

A sessão fica ligada ao professor, à turma e à versão aprovada vigente no início (RF-14, RN-10). Ela tem três estados: Em andamento, Pausada e Encerrada.

- **Início:** a `InicioDeSessao` recebe a turma e o cenário e só aceita o perfil Professor. Ela recusa uma turma que não existe e um cenário sem versão aprovada (RN-01).
- **Controles:** a `ControlesDaSessao` pausa, retoma, reinicia e encerra (RF-17). Só o professor que iniciou a sessão a controla. Pausar e retomar gravam um evento em `evento_sessao`, com o motivo da pausa. Reiniciar grava o ponto de corte: a tela fica limpa, mas as mensagens continuam no banco (RN-19). Sessão encerrada não aceita nenhum controle.
- **Perguntas disparadoras:** o painel do professor lista as perguntas disparadoras da versão da sessão (RF-18). Elas ficam só no painel, nunca na área projetada. O clique leva a pergunta ao campo de envio sem enviar, para o professor ajustar antes. Com a sessão pausada ou no limite de perguntas, ficam bloqueadas junto com o campo.
- **Controle de tempo:** o tempo de conversa conta desde o início, sem as pausas (RF-19). Ao chegar à duração prevista do cenário, o painel só avisa, sem interromper a conversa. Aos 50 minutos de conversa, a sessão pausa sozinha com o motivo `LIMITE_50_MINUTOS`, e retomar pede a confirmação do professor (RN-17). Depois dessa confirmação, ela não pausa de novo pelo tempo.
  - **Onde o limite é conferido:** toda mudança que trava a sessão (pausar, retomar, reiniciar, encerrar e gravar a pergunta) confere o limite antes de mudar. A leitura da tela confere primeiro com o estado do Redis, sem ir ao banco, e só trava a sessão quando o tempo passou.
  - **Com a tela aberta:** o cronômetro pede o painel de novo aos 50 minutos e repete o pedido a cada 10 segundos se ele falhar.
  - **Com a tela fechada:** a pausa é feita na próxima leitura ou mudança, registrada no momento dos 50 minutos. Se algo já foi registrado depois desse momento, como uma pausa e retomada do professor ou uma mensagem, a pausa fica no último registro, para o histórico, refeito em ordem de data, não sair fora de ordem.
- **Uma sessão por turma:** só a sessão Em andamento bloqueia a turma, pelo índice único `uq_sessao_em_andamento_por_turma` (RN-10). A sessão pausada não impede outra, mas também não volta enquanto a outra estiver em andamento.
- **Estado no Redis:** cada sessão tem a chave `sessao:<id>:estado`, com status, motivo da pausa, tempo em pausa, ponto de reinício, contador de perguntas e as 20 últimas mensagens da tela. A chave é gravada só depois que a transação é confirmada, e a validade recomeça a cada gravação (`sessoes.estado.validade`, 6 horas por padrão).
- **Reconstrução:** o PostgreSQL é a fonte da verdade. Os controles (pausar, retomar, reiniciar e encerrar) sempre partem do estado refeito a partir de `sessao`, `evento_sessao` e `mensagem`, com a sessão travada, e nunca da chave do Redis, que pode ainda não ter recebido a gravação do controle anterior. A chave serve à leitura da tela: se ela sumir ou discordar do banco, o estado é refeito e gravado de novo (RNF-04). Falha do Redis não derruba a aula.
- **Retomada após falha:** recarregar a página refaz a tela a partir do Redis, ou do banco se a chave tiver sumido, com a conversa, o estado e o tempo (RF-20, RNF-04). O canal da resposta (`ConversaDaSessao.entregarResposta`) cobre os casos de volta:
  - se a página foi recarregada ou a conexão caiu no meio da resposta e a resposta antiga ainda está sendo gerada, o canal novo espera ela terminar, até 60 segundos, e recebe ela inteira, sem outra chamada ao modelo. O texto já exibido é apagado ao reabrir o canal, para não repetir;
  - se o servidor já percebeu a queda e cancelou a resposta antiga, a pergunta é respondida de novo;
  - se a espera passar de 60 segundos, a tela mostra a falha, e o "Tentar de novo" entrega a resposta gravada quando ela terminar;
  - se a pergunta foi respondida enquanto a tela estava fora, recebe a resposta gravada;
  - se a resposta não chegou ao fim, a pergunta continua pendente e é respondida de novo.

  Na falha do provedor, o "Tentar de novo" troca só a resposta (`GET /sessoes/{id}/resposta-pendente`), sem recarregar a página. Se a conexão cair no envio de uma pergunta ou de um controle, a tela avisa, e a pergunta digitada continua no campo.
- **Mensagens:** quem gravar mensagens (RF-16) precisa usar o horário da aplicação em `mensagem.criado_em`, porque o ponto de reinício também usa esse relógio.

### Encerramento e registro de engajamento (RF-29)

Ao encerrar, a professora registra a participação da turma, e o sistema grava na sessão os contadores que as métricas vão usar (RN-28).

- **Na tela:** o botão Encerrar do painel, ou o atalho E, abre o modal `#encerramento` (`sessoes/encerramento.html`). Ele é o único caminho que encerra a sessão.
  - **Participação da turma:** cinco opções de 1 a 5. Só o 1 (Quase ninguém), o 3 (Cerca de metade) e o 5 (Praticamente todos) têm nome, como no RN-28 (`NotaDeEngajamento`).
  - **Dois envios:** "Encerrar sessão", com a nota, e "Encerrar sem registrar" (`semRegistro=true`), que vale mesmo com uma nota marcada. O "Encerrar sessão" vem primeiro no HTML, para ser o botão do Enter; o rodapé invertido no `app.css` o mantém à direita.
  - **Recusa:** sem nota e sem o "sem registrar", ou com uma nota fora de 1 a 5 ou que não é número, o servidor devolve o mesmo modal com o aviso em `role="alert"`, com status 200, como na sinalização. Nada é encerrado. A nota é exigida pelo servidor, e não pelo `required` dos rádios.
  - **Quem encerra:** só a professora da sessão. Outro professor recebe 403 (RN-10).
- **O que fica gravado:** a `ControlesDaSessao.encerrar` recebe a participação de forma explícita (`ParticipacaoDaTurma`: nota de 1 a 5 ou não registrada) e faz tudo numa transação:
  1. trava a sessão e aplica a pausa dos 50 minutos, se ela chegou (RN-17);
  2. encerra a sessão e fecha a pausa aberta, de qualquer motivo, que entra no tempo em pausa;
  3. conta, no banco e com a sessão travada, as perguntas da turma (linhas `TURMA`, inclusive as de antes de um reinício e a pergunta cuja resposta foi bloqueada) e as respostas do personagem (linhas `IA`; a resposta bloqueada não é gravada);
  4. grava status, `encerrada_em`, `engajamento`, `perguntas_turma`, `respostas_ia`, `duracao_efetiva_seg` e `tempo_pausa_seg` num único `UPDATE`;
  5. publica o evento `SessaoEncerrada` na mesma transação. O Redis só é gravado depois da confirmação.
- **Tempos em segundos inteiros:** o tempo total e o tempo em pausa são truncados uma vez cada, e a duração efetiva é a diferença, para duração + pausa dar exatamente fim − início (`RegistroDoEncerramento`).
- **Sem nota, fora das métricas (RN-28):** a sessão encerrada sem nota grava os contadores do mesmo jeito, e o evento sai com `engajamento` nulo. Quem a deixa de fora é o módulo Métricas, em `SessaoMedida.entraNasMetricas()` (veja [Consulta dos indicadores](#consulta-dos-indicadores-rf-31)).
- **Resposta que chega depois do encerramento:** se a professora encerra enquanto a resposta do personagem ainda chega, ela é gravada depois e soma 1 em `respostas_ia`, na mesma transação e com a sessão travada, para o contador continuar igual às respostas gravadas. Só soma na sessão que tem contadores. O `SessaoEncerrada` não sai de novo; quando o contador de fato soma, sai o `RegistroDaSessaoAtualizado`, com o retrato novo, para as métricas.
- **No máximo um `RegistroDaSessaoAtualizado` por sessão (premissa):** as duas fontes do evento não se cruzam. A resposta tardia só soma na sessão com contadores, e há no máximo uma, porque a sessão encerrada não aceita resposta nova e há uma resposta por vez. A retenção só publica quando os contadores faltavam, na sessão anterior ao RF-29, e uma vez só. Por isso o momento do retrato só precisa ficar depois do encerramento (`EventosDaSessao.atualizacao`); os testes estão no `RecalculoNasMetricasTest`. Se surgir um segundo publicador para a mesma sessão, o momento precisa passar a depender da última atualização publicada, como no quiz (`AplicacaoDoQuiz.depoisDoRegistroAnterior`), o que pede uma coluna nova, `sessao.registro_atualizado_em`.
- **Resumo** (`/sessoes/{id}/encerrada`): mostra o que foi gravado, sem recalcular: a participação ("3 de 5 · Cerca de metade"; o 2 e o 4 só com o número), as perguntas, as respostas, o tempo de conversa e o tempo em pausa. Sem nota, mostra "Participação não registrada".
- **Sessões encerradas antes do RF-29:** não têm nota nem contadores. O resumo refaz as perguntas e os tempos do histórico, como antes, mostra "Participação não registrada" e deixa as respostas com "—", porque elas não eram contadas. Elas não entram nas métricas, e nenhuma migration as preenche (RNF-12). Quem preenche os contadores delas é a retenção das conversas, antes de apagar as mensagens; a nota continua vazia (veja [Retenção das conversas](#retenção-das-conversas-rn-33-rnf-15)). Nas métricas, o backfill as leva a `metrica_sessao` sem contadores, e elas aparecem só na contagem do que ficou de fora.
- **No banco:** a CHECK `ck_sessao_engajamento_so_encerrada` só aceita engajamento na sessão encerrada. Os contadores não têm CHECK de preenchimento: a garantia fica na aplicação, por causa das sessões anteriores ao RF-29 (`docs/stack.md`, seção 6).
- **Log de auditoria:** o encerramento não vai ao log, porque o RN-35 não o lista entre as ações críticas.
- **Limitações conhecidas:**
  - **Verificação visual:** o tamanho dos rádios, o foco ao abrir o modal, as setas e o Enter não têm teste automatizado. Os testes conferem o HTML gerado, a ordem dos botões e a regra de CSS; o resto precisa ser conferido à mão no navegador.

### Retenção das conversas (RN-33, RNF-15)

As conversas das sessões ficam guardadas até 90 dias depois do fim da POC e então são apagadas por um job agendado.

- **Prazo:** `sessoes.retencao.fim-da-poc` (variável `RETENCAO_FIM_DA_POC`, no formato `AAAA-MM-DD`) é o último dia da POC. O último dia em que as conversas ficam guardadas é ele mais 90 dias, no fuso da escola (`sessoes.retencao.fuso`); a partir do dia seguinte, o prazo está vencido (`PrazoDeRetencao`). Sem a data, nada é apagado. Uma data em outro formato impede a aplicação de subir.
- **Quando roda:** a `AgendaDaRetencao` chama a `RetencaoDasConversas` uma vez por dia, às 3h da escola (`sessoes.retencao.agenda`). Os testes desligam a execução agendada (`sessoes.retencao.executar-automaticamente`, variável `RETENCAO_EXECUTAR`).
- **O que faz,** depois do prazo e numa transação só:
  1. trava a retenção com `pg_try_advisory_xact_lock`, para duas instâncias não rodarem juntas; a que não consegue a trava não faz nada;
  2. confere, uma a uma, as sessões abertas e as encerradas que têm mensagens ou estão sem algum contador (`RetencaoDaSessao`). Cada sessão é travada com `FOR UPDATE`, como na gravação da resposta que chega depois do encerramento, e roda num savepoint só dela (`ExclusaoDasConversas.isolado`);
  3. encerra a sessão aberta esquecida (`Sessao.esquecida`): a que está há mais de `sessoes.retencao.sem-atividade` (6h) sem nenhum registro. Ela é encerrada no último registro, e não na hora da retenção, para o tempo em pausa não contar os dias em que ficou esquecida (`Sessao.encerrarEsquecida`); a pausa dos 50 minutos entra antes, se chegou (RN-17). Fica sem a nota, então fora das métricas (RN-28), e o `SessaoEncerrada` sai como no encerramento comum;
  4. calcula os contadores das sessões encerradas que estão sem eles, como as anteriores ao RF-29, a partir das mensagens e dos eventos, com a mesma conta do encerramento (`RegistroDoEncerramento.refazer`). A nota não é inventada: a sessão continua fora das métricas (RN-28). Por último, depois de apagar as mensagens, publica o `RegistroDaSessaoAtualizado`, com os contadores lidos da sessão, para a sessão chegar às métricas;
  5. apaga as mensagens da sessão quando o domínio libera (`Sessao.conversaPodeSerApagada`): encerrada, com os quatro contadores e há mais de 6h sem nenhum registro. A espera garante que uma resposta da IA ainda chegando não seja gravada depois da exclusão, sem a pergunta; a sessão encerrada há pouco tem a conversa apagada numa execução seguinte. O `DELETE` confere de novo o status e os contadores;
  6. grava a execução em `execucao_retencao`: quando rodou, o fim da POC usado, quantas sessões esquecidas foram encerradas, quantas receberam contadores, quantas mensagens foram apagadas e em quantas sessões a retenção falhou.
- **O que fica:** a sessão, com a nota, os contadores e os presentes, os eventos de pausa e retomada, o resultado do quiz (`resultado_quiz`), os metadados das respostas (`resposta_ia_meta`, com tokens e custo), os casos bloqueados, as sinalizações, que perdem só a referência à mensagem (`ON DELETE SET NULL`) e guardam a cópia dos textos, e as versões dos cenários.
- **Referências aos metadados:** as que têm `ON DELETE SET NULL` (`caso_bloqueado`, `sinalizacao`, `quiz_sugerido_por_ia`) são só precaução, porque nada apaga `resposta_ia_meta`. Os comentários das migrations `V20261111_2301`, `V20261126_1500` e `V20261201_1103` dizem que a retenção apaga os metadados (e, na sinalização, a sessão), mas isso não acontece. Elas já foram aplicadas e não podem ser editadas, porque o Flyway confere a soma de cada uma.
- **Sessões abertas:** a sessão em andamento ou pausada usada há menos de 6h pode estar numa aula e fica como está, com as mensagens. A esquecida é encerrada e tem a conversa apagada na mesma execução.
- **Falha numa sessão:** o savepoint desfaz só o que foi feito nela, que fica como estava, com as mensagens. O erro vai para o log, a falha entra em `sessoes_com_falha`, e as outras sessões seguem; a execução seguinte tenta de novo. O savepoint é feito direto na conexão JDBC da transação, porque o `JpaTransactionManager` não aceita `NESTED` com o Hibernate.
- **Registro (RNF-15):** antes do prazo, ou sem a data, o job não grava nada. Depois do prazo, toda execução é registrada, mesmo sem nada a apagar. Se a execução falhar fora das sessões, como no próprio registro, nada é apagado nem registrado, o erro vai para o log, e a do dia seguinte tenta de novo.
- **Agendamento:** o `@EnableScheduling` fica na `LabSimulacoesApplication`, e cada tarefa agendada é um bean ligado pela própria propriedade (`AgendaDaRetencao`, `AgendaDaVerificacao`). O agendador tem uma thread por tarefa (`spring.task.scheduling.pool.size=2`), para uma retenção demorada não atrasar a conferência do custo diário (RNF-13).
- **Backups:** os backups da VM ainda têm as conversas por até `BACKUP_RETENCAO_DIAS` depois da exclusão (veja `docs/operacao/hospedagem.md`).

### Aplicação do quiz (RF-28)

Depois da simulação, o professor projeta o quiz da versão do cenário com que a sessão começou (RN-08), a turma responde sem se identificar (mãos levantadas, cartões ou papel) e ele registra só a contagem por alternativa e o número de presentes (RN-27). Nenhum dado de estudante é gravado (RNF-01).

- **Caso de uso:** a `AplicacaoDoQuiz` só aceita o perfil Professor e só a sessão de quem a conduz (RN-10). `quiz(sessaoId)` devolve as questões para projetar, numeradas a partir de 1, e o resultado já registrado, se houver. `registrar(sessaoId, resultado)` grava os presentes e as contagens.
- **Regras:** `ResultadoDoQuiz` exige ao menos um presente e ao menos uma questão, sem repetir, com a contagem das 4 alternativas (zero vale). A soma das respostas de uma questão não passa dos presentes, e a recusa (`RespostasAlemDosPresentes`) aponta a questão. Uma questão que não chegou a ser aplicada fica de fora, para não se confundir com uma que ninguém respondeu.
- **Quando:** em qualquer estado da sessão, inclusive encerrada, porque a contagem de papéis pode terminar depois da aula. Registrar de novo substitui o registro anterior inteiro, para corrigir uma contagem.
- **Sem quiz:** se a versão da sessão foi aprovada sem quiz, o caso de uso recusa com `QuizIndisponivel`. A versão aprovada não muda; o quiz vem nas sessões iniciadas com a versão nova.
- **Banco:** os presentes ficam em `sessao.presentes`, e as contagens em `resultado_quiz`, uma linha por alternativa, ligada à sessão e à `alternativa`, de onde as métricas sabem qual é a correta (RF-31). Um trigger só aceita alternativa do quiz da versão da sessão. A regra da soma fica no domínio, e outro trigger impede que `sessao.presentes` fique nulo ou abaixo da maior soma já gravada de uma questão, para o resultado gravado sempre poder ser lido (RN-27). Na correção, as contagens antigas são apagadas antes de gravar os presentes novos. As contagens sobrevivem à exclusão das conversas (RN-33).
- **API de Cenários:** a `VersaoAprovada` traz o quiz (`QuestaoAprovada`), com o enunciado, a habilidade, as alternativas e a correta.
- **Métricas (RF-31):** o `registrar` publica o `QuizRegistrado` na mesma transação, no registro e na correção, com os presentes e, por questão aplicada, as respostas e os acertos, contados pela alternativa correta. O momento do registro vem sempre depois do anterior da mesma sessão, lido com a sessão travada, para a correção valer mais que o registro que ela corrige.
- **Tela (#53):** "Ir para o quiz", no painel da projeção, abre `/sessoes/{id}/quiz`, como no protótipo: a questão em fonte grande à esquerda e, no painel, os presentes e a contagem de cada alternativa com − e +. A tela soma as contagens e trava o avanço quando a soma passa dos presentes; o servidor confere de novo (`QuizController`) e volta aberto na questão a corrigir. Ao finalizar, a projeção volta com o encerramento aberto, para registrar a participação (RF-29). Na sessão encerrada, o resumo mostra se o quiz foi registrado e leva a aplicá-lo ou corrigi-lo.
- **Sessão de controle (RF-30):** o convite "Registrar sessão de controle" da página inicial abre a preparação com a aula expositiva marcada (`/sessoes/nova?tipo=CONTROLE`). A projeção dela também tem o "Ir para o quiz", sem o aviso de IA.

### Bloqueio de dados pessoais

Um texto digitado com padrão de dado pessoal não vai ao provedor (RF-21, RN-13, RNF-01).

- **Onde:** a `BloqueioDeDadosPessoais`, na API do `ia`, usa os padrões de `DadosPessoais`, só com expressões regulares em Java. Fica no `ia` porque o teste do curador está em `cenarios`, que não pode depender de `sessoes`.
- **Caminhos:** a pergunta da sala (`ConversaDaSessao`), o tema da sugestão (`SugestaoDeCenarios`) e a pergunta do teste do curador (`TesteDoCenario`) passam pelo bloqueio antes de qualquer chamada ao provedor, inclusive a moderação. A moderação já envia o texto, e um texto impróprio vira caso na fila do curador com o texto copiado.
- **Segunda barreira:** a porta `AdaptadorDeIa` confere de novo a pergunta, em `responder`, e o tema, em `sugerirCenario`. A `moderar` fica de fora, porque também recebe as frases geradas pela IA, que ninguém pode reescrever.
- **Fora do escopo:** o conteúdo do cenário (contexto, fontes, objetivos e o resto), escrito por professores e curadores, ainda não passa pelo bloqueio. Fica para outra issue.
- **O que bloqueia:**
  - **E-mail**, também escrito com "arroba", "(arroba)", "(at)" e "ponto". O @ e o ponto valem colados ou com um espaço de cada lado, nunca de um lado só, para "Siga @santosdumont. Ele voou" não bloquear.
  - **Telefone:** celular de 9 dígitos começando com 9, com ou sem DDD e +55; fixo com o DDD entre parênteses ou depois do +55; 10 ou 11 dígitos seguidos começando com DDD. O fixo sem DDD só bloqueia com uma palavra de telefone por perto ("tel", "whatsapp", "ligar"...). Números públicos também bloqueiam.
  - **CPF** com e sem pontuação, com espaço, ponto ou hífen entre os blocos, sem conferir os dígitos verificadores.
  - **Endereço:** CEP, logradouro com número depois da vírgula ou de "nº" ("Rua das Flores, 123"), quadra e lote, e complemento a até uns 40 caracteres do logradouro com nome ("Rua das Flores, apto 12"). "Logradouro, número" bloqueia mesmo num contexto histórico, menos quando o número logo depois da vírgula é um ano de 1500 a 2099 ou uma porcentagem. O nome do logradouro não tem ponto, para a busca não atravessar o fim da frase, exceto em até três títulos abreviados logo no começo dele: dr, dra, prof, profa, pres, cel, gen, eng, sta, sto, des, min, cap, mal, ten, av e r ("Rua Dr. Fulano, 12", "Av. Pres. Vargas, 500").
- **O que não bloqueia:** códigos da BNCC, datas, anos e intervalos de anos ("1914-1918", também com meia-risca), notas, medidas, valores, URLs, logradouros sem número ("Rua 25 de Março", "moro na rua das Flores") e "logradouro, ano" ("A rua principal, 1920 foi asfaltada"). Por isso "Avenida Paulista, 1578" passa, e "Avenida Paulista, nº 1578" bloqueia.
- **Limitações conhecidas:**
  - **Falsos positivos:** números de 10 dígitos que parecem telefone com DDD, como 1234567890 e 2147483647, e um logradouro seguido de vírgula e número que não é endereço ("A questão 3, item 2 da Avenida Brasil, 5 alunos acertaram").
  - **Falsos negativos:** e-mail por extenso sem parênteses e sem "ponto" ("fulano arroba exemplo com"); "at" e "dot" sem parênteses ou colchetes; e-mail com espaço de um lado só do @ ou do ponto; números por extenso; número sem vírgula nem "nº" ("Rua das Flores 123"); abreviação fora da lista ("Rua Alm. Barroso, 10") ou no meio do nome; "Tv." como travessa; número da casa de 1500 a 2099 logo depois da vírgula, sem "nº"; e dígitos de outros sistemas de escrita, como os árabe-índicos (٩٨٧٦٥-٤٣٢١), que a normalização não troca por 0 a 9.
- **Traços:** a meia-risca, o travessão, os outros traços e o sinal de menos valem como hífen ("98765–4321").
- **Normalização:** só para a busca, sem acentos, em minúsculas, sem caracteres invisíveis e com os espaços juntados. Nenhuma regra tem quantificador aninhado, e o tempo cresce em linha com o texto.
- **Ao bloquear:** nada é gravado, e nada vai para log, evento ou auditoria. A exceção `TextoComDadoPessoal` leva só o tipo. O aviso nomeia o tipo sem repetir o dado: "A pergunta parece ter um dado pessoal (telefone). Reescreva sem e-mail, telefone, CPF ou endereço, e não digite nomes de estudantes."
  - **Na sala:** volta 422, a sessão continua em andamento, a pergunta não conta no limite (RN-18) e o texto fica no campo. O `projecao.js` faz o HTMX trocar as respostas de erro do formulário que vêm com o `HX-Retarget` para a área de avisos (400, 409, 422 e 503), que por padrão ele não troca.
  - **Pergunta já pendente com dado pessoal**, como uma gravada antes do bloqueio: a `ConversaDaSessao` confere antes de chamar o adaptador, tira a pergunta da espera como no bloqueio da resposta e o canal manda o evento SSE `dado-pessoal`. Ao reabrir o canal, como ao recarregar a página, o aviso é o mesmo, e não o da moderação. A sessão não pausa, não abre caso e volta a aceitar perguntas, e o bloqueio conta uma vez só na métrica.
  - **Na sugestão e no teste do curador:** o pedido volta com o aviso, mas sem o texto bloqueado, para a tela não repetir o dado. A sugestão não gasta a cota de pedidos, e o teste não ocupa vaga do teto.
- **Métrica:** `lab.privacidade.bloqueio`, com a tag `tipo` (`email`, `telefone`, `cpf` ou `endereco`). Nenhum usuário, sessão ou texto vira tag.
- **Tamanho:** a pergunta da sala e a do teste têm no máximo `PedidoDeFala.TAMANHO_MAXIMO_DA_PERGUNTA` (1000) caracteres, conferidos também no servidor.

### Sinalização de erro

Professor e curador sinalizam uma resposta da IA com possível erro (RF-23, RN-21), pelo `RegistroDeSinalizacao`, na Auditoria.

> **A sinalização grave do professor suspende o cenário na hora (RN-23a).** Quem decide é o módulo Cenários, ao receber o evento `SinalizacaoRegistrada`, e as sessões em andamento do cenário pausam. Veja [Suspensão e reativação de cenários (RF-25)](#suspensão-e-reativação-de-cenários-rf-25).

- **O que se informa:** o tipo (erro histórico, erro científico, anacronismo, saída do personagem ou conteúdo inadequado), a gravidade percebida (leve, moderada ou grave, com os critérios do RN-22) e uma justificativa de até 500 caracteres. O limite fica na aplicação, e não no banco, para mudar sem migration.
- **Quem e até quando:**
  - O professor sinaliza só respostas das próprias sessões, durante a sessão ou até 7 × 24 horas depois do encerramento, com o limite incluído (`PrazoDaSinalizacao`). Uma sessão que nunca foi encerrada conta do início. A sessão de outro professor é tratada como inexistente (RN-37).
  - O curador sinaliza qualquer resposta, a qualquer momento.
  - Quem tem os dois perfis sinaliza como professor na própria sessão, dentro do prazo, e como curador nos outros casos. O perfil fica gravado, porque só a sinalização grave feita como professor suspende o cenário na hora (RN-23a).
  - Cada pessoa sinaliza uma resposta uma vez só; outra pessoa pode sinalizar a mesma resposta.
- **O que é copiado:** a pergunta e a resposta inteiras, o início e o professor da sessão, a versão do cenário e o provedor, o modelo e a versão do prompt da resposta, em JSONB (`OrigemDasRespostas`, no `ia`). A retenção (RN-33) apaga só a mensagem, e a referência a ela fica nula. As referências à sessão e aos metadados também ficam nulas se eles forem apagados um dia, e a sinalização continua completa (`SinalizacaoAposARetencaoTest`). Uma resposta antiga gravada sem metadados é sinalizada sem a cópia deles.
- **Dados pessoais:** a justificativa passa pelo `BloqueioDeDadosPessoais`, porque fica gravada para sempre (RNF-01). A pergunta e a resposta copiadas não passam: a sinalização não pode ser recusada pelo conteúdo que ela denuncia.
- **Evento e métrica:** o `SinalizacaoRegistrada` leva só ids e códigos, sem nenhum texto. A métrica `lab.auditoria.sinalizacao` conta por `tipo` e `perfil`. O log registra os ids da sinalização e da sessão, o tipo e o perfil, sem nenhum texto.
- **Relógio:** o prazo usa o `RelogioDaAuditoria`, que os testes trocam por um momento fixo. O de Sessões é interno àquele módulo.
- **Na tela, depois da aula:**
  - **Sessões recentes** (`/sessoes/revisao`): as sessões do professor ainda no prazo, cada uma com o limite para sinalizar. O link fica na tela de nova sessão.
  - **Revisão da conversa** (`/sessoes/{id}/revisao`): a conversa gravada, só para leitura, com "Sinalizar possível erro" em cada resposta do personagem enquanto o prazo vale. Depois dele, a conversa continua visível, sem o botão. O link fica na tela de sessão encerrada.
  - A sessão de outro professor responde 404, como uma que não existe. A regra de quem pode sinalizar é a mesma do caso de uso (`QuemSinaliza`), então a tela só mostra o botão quando a sinalização seria aceita.
  - O envio vai pelo HTMX e volta com o fragmento do formulário, com status 200 também na recusa, como na curadoria: o aviso aparece no lugar do formulário, sem o ajuste de 4xx do `projecao.js`. Na recusa por dado pessoal, a justificativa não volta à tela.
  - As rotas de `/sessoes` são só do perfil Professor, então o curador sem esse perfil ainda não tem tela para sinalizar.
- **Na tela, durante a aula (#43):** o botão "Sinalizar erro" do painel do modo projeção (atalho S) abre um modal com a última resposta do personagem (`/sessoes/{id}/sinalizacao`), o tipo, a gravidade (começa em Moderada) e a justificativa. Vale também com a sessão pausada. O envio volta com o mesmo modal, com a confirmação ou a recusa, e usa o mesmo caso de uso da revisão.
- **Avisos no modo projeção (#43):** a área projetada mostra só o que a turma pode ver. As recusas da pergunta (dado pessoal, bloqueio, limite), a falha do provedor com o "Tentar de novo", a pausa automática, o tempo previsto e a sugestão do quiz ficam na área de avisos do painel (`#aviso-da-sessao`, com `hx-preserve`). Na conversa ficam só avisos neutros: "Resposta não exibida", "Resposta não recebida" e "Pergunta não enviada". Com o painel oculto, o botão "Mostrar painel" ganha um ponto quando chega um aviso novo.
- **Fora destas issues:** a taxa de erros (RN-29), que veio com o RF-31 (veja [Consulta dos indicadores](#consulta-dos-indicadores-rf-31)), e uma tela para o curador sinalizar respostas. A triagem com a gravidade final (RF-24) e a fila do curador (#44) estão em [Triagem e log de auditoria na tela](#triagem-e-log-de-auditoria-na-tela); a suspensão e a pausa das sessões, em [Suspensão e reativação de cenários (RF-25)](#suspensão-e-reativação-de-cenários-rf-25).

### Observabilidade e custo da IA

O RNF-13 pede latência, erros, tokens e custo por sessão, e um alerta ao administrador quando o custo do dia passar do custo diário máximo dos parâmetros.

- **Metadados de cada resposta:** `resposta_ia_meta` guarda tokens, custo e latência (RNF-10), e agora a `finalidade` (`FALA_EM_SALA`, `TESTE_DO_CURADOR` ou `SUGESTAO`) e a `referencia_id`, que quem chama informa no `PedidoDeFala` (na sala, o id da sessão). O adaptador grava sem saber o que a referência significa. A sugestão grava `SUGESTAO` sozinha. Os metadados gravados antes da #31 ficam sem finalidade. Um pedido montado com o construtor antigo, de três argumentos, também.
- **Custo por sessão:** `ConsumoDaIa.daReferencia(FALA_EM_SALA, sessaoId)` soma todas as respostas da sessão, inclusive as bloqueadas pelo filtro e as que vieram vazias, que não viram mensagem. O administrador consulta na aba **Consumo** (`/admin/consumo`), pelo número da sessão. Nada é agrupado por professor (RN-31).
- **Custo do dia:** soma `resposta_ia_meta` da meia-noite à meia-noite no fuso `metricas.custo.fuso` (`America/Sao_Paulo`). O banco é a fonte da verdade. Entram a fala em sala, o teste do curador e a sugestão; a moderação não tem custo. Respostas sem tokens informados ficam sem custo e são contadas à parte, e então o custo real é maior que o mostrado.
- **Preço de cada uso:** cada resposta é precificada pela tarifa do modelo e do nível de serviço que usa. A fala do personagem, na sala e no teste do curador, usa `ia.preco.*` (`IA_PRECO_ENTRADA` e `IA_PRECO_SAIDA`, com a tarifa do nível prioritário por padrão). A sugestão de cenário, que roda no nível padrão, usa `ia.sugestao.preco.*` (`IA_PRECO_SUGESTAO_ENTRADA` e `IA_PRECO_SUGESTAO_SAIDA`, com a tarifa desse nível). Ao trocar o modelo ou o nível de um uso, troque o preço dele junto.
- **Alerta:** a `VerificacaoDoCustoDiario` roda a cada `metricas.custo.verificacao` (5 minutos) e, quando o custo do dia passa do limite (estritamente), grava uma linha em `alerta_custo_diario` e escreve um WARN no log. É um alerta por dia, garantido pela chave primária, mesmo depois de um reinício ou com duas instâncias. Ele não se repete se o limite mudar no mesmo dia. Sem limite definido, não há alerta. Enquanto houver alerta hoje, todas as abas da administração mostram o aviso no topo, com o custo calculado na hora. A conferência agendada fica desligada nos testes (`metricas.custo.verificar-automaticamente`, variável `METRICAS_CUSTO_VERIFICAR`).
- **Micrometer:** além dos timers do RNF-03, o adaptador registra os contadores `lab.ia.custo` (em dólares) e `lab.ia.tokens` (tag `tipo`, `entrada` ou `saida`), as duas com as tags `finalidade` e `modelo`, e `lab.ia.falha` (tag `motivo`: `resposta-vazia` ou `sem-roteiro`). A sugestão virou a etapa `sugestao` de `lab.ia.chamada`. Nenhum id de sessão, usuário ou cenário vira tag. Os contadores recomeçam a cada subida da aplicação.
- **Contagem repetida de tokens:** o Spring AI já conta os tokens em `gen_ai.client.token.usage`, por modelo e tipo (`input` e `output`), o que foi confirmado em execução (`TetoDeTokensNaRequisicaoTest`). O `lab.ia.tokens` repete essa contagem para separar por finalidade, que o Spring AI não conhece.
- **Exposição:** o Actuator expõe o `health` e o `prometheus` na porta de gerenciamento (8081), que o Prometheus do compose lê; o Caddy só leva o `health` até ela. Além das métricas acima, `simulacao.primeira.frase` mede o tempo até a primeira frase (RNF-03) e `simulacao.ia.erros` conta as falhas da IA; veja [Observabilidade](docs/ies/observabilidade.md).

### Triagem e log de auditoria na tela

A fila de triagem (RF-24) e a consulta do log (RF-26) ficam na Auditoria, nas telas da #44.

- **Fila de triagem** (`/curadoria/sinalizacoes`, só do curador):
  - É a aba "Sinalizações" da fila do curador, ao lado de "Cenários", como no protótipo. Cada fila é de um módulo, então o número da outra aba vem pelo HTMX (`/curadoria/contagem` e `/curadoria/sinalizacoes/contagem`).
  - As pendentes aparecem da mais antiga, com o prazo de 2 dias úteis. As que passaram dele ficam em destaque (RN-24). O título do cenário vem de `CenariosAprovados`, por isso a Auditoria depende de Cenários.
  - "Confirmar" e "Descartar" abrem um modal com a pergunta, a resposta e a justificativa. Na confirmação, o curador escolhe a gravidade final (RN-22), que começa na percebida. A triagem volta para a fila com a confirmação ou a recusa, como a aprovação de cenários. Se outro curador já triou, a tela avisa e nada muda.
- **Destaque para o administrador:** as telas de administração e a do log mostram quantas sinalizações passaram do prazo e o dia da mais antiga, sem os textos (RN-24, RN-37; `TriagemAtrasadaNaAdministracao`).
- **Log de auditoria** (`/auditoria/log`, do curador e do administrador):
  - Só leitura, da ação mais recente, com a ação em palavras, o que ela afetou, quem fez e quando. Os filtros de período (dias inteiros no fuso da escola), usuário e ação se combinam, e as páginas seguintes continuam da última linha mostrada.
  - O administrador vê a tela como a aba "Log de auditoria" da administração; o curador chega pela fila.
  - Os nomes vêm de `UsuariosDaEscola`, porque o log guarda só o id de quem fez a ação.

### Suspensão e reativação de cenários (RF-25)

As regras de gravidade suspendem e reativam o cenário sozinhas (RN-23), e as sessões em andamento dele pausam (RN-25). Não há tela nova: o professor vê o aviso no painel da sessão, e o curador vê o resultado no log.

- **Regras (RN-23):**
  - **(a)** Uma sinalização feita como professor, com gravidade percebida grave, suspende o cenário na hora, por precaução, enquanto não é triada. Feita como curador, espera a triagem.
  - **(b)** Um erro confirmado com gravidade final grave, de qualquer perfil, mantém o cenário suspenso até uma versão nova ser aprovada.
  - **(c)** Três sinalizações confirmadas com gravidade final moderada, na mesma versão, também suspendem. A grave confirmada não entra nessa conta, porque já suspende sozinha, e a leve não conta.
  - **(d)** Se o curador descartar a sinalização que causou a suspensão, o cenário volta a Aprovado. Confirmar a grave do professor com gravidade menor também tira a suspensão de precaução; se a gravidade final for moderada, ela passa a contar para a regra (c).
- **Como o sistema decide:** a suspensão não é guardada como causa. A cada sinalização ou triagem, a `RegrasDeGravidade` refaz a decisão a partir das sinalizações da **versão vigente** (`sinalizacao_do_cenario`). Assim o cenário só volta a Aprovado quando nenhum motivo restar: descartar uma sinalização que não causou a suspensão não reativa nada. Com mais de um motivo, vale o mais forte, nesta ordem: `ERRO_GRAVE_CONFIRMADO`, `SINALIZACAO_GRAVE` e `TRES_ERROS_MODERADOS`.
- **Quem decide:** o módulo Cenários, pelos eventos `SinalizacaoRegistrada` e `SinalizacaoTriada` da Auditoria, sem depender dela (`OuvinteDeSinalizacoes` e `SuspensaoAutomatica`).
  - Em cada evento: acha o cenário pela versão, trava o cenário, guarda a sinalização, refaz as regras e só então muda o status. A trava faz duas triagens do mesmo cenário ao mesmo tempo serem decididas uma depois da outra.
  - A sinalização é guardada uma vez só, mesmo que o evento chegue de novo, e a triagem pode chegar antes do registro: as duas ordens dão o mesmo resultado.
  - Versão que não é a vigente e cenário fora de Aprovado ou Suspenso (arquivado, rascunho, em curadoria) ficam só registrados, com um INFO "ignorada" no log da aplicação.
- **Reativação:** por descarte (`SINALIZACAO_DESCARTADA`), por rebaixamento da gravidade (`GRAVIDADE_REBAIXADA`) ou pela aprovação da versão nova (`NOVA_VERSAO_APROVADA`). Na aprovação, a `AprovacaoDeCenario` publica o `CenarioReativado` na mesma transação, junto com o `CenarioAprovado`. Depois disso, uma triagem tardia de uma sinalização da versão antiga não suspende de novo.
- **Sessões (RN-25):**
  - As sessões **em andamento** do cenário, de qualquer versão, pausam com o motivo `CENARIO_SUSPENSO` (`OuvinteDeSuspensao` e `PausaPorSuspensao`, em Sessões, pelo evento `CenarioSuspenso`). Cada sessão é travada e pausa na própria transação, como nos controles; o Redis é gravado depois da confirmação.
  - O painel avisa: "O cenário foi suspenso pela curadoria e a sessão foi pausada. Corrija o erro com a turma e retome, ou encerre a sessão." Os botões Retomar e Encerrar continuam lá, e retomar vale com o cenário ainda suspenso.
  - A reativação **não** retoma as sessões sozinha: quem decide continuar é o professor.
  - Novas sessões com o cenário suspenso ficam bloqueadas, porque ele não tem versão que vá para a sala (RN-01). A preparação avisa: "Este cenário não está aprovado agora (pode ter sido suspenso pela curadoria). Escolha outro da biblioteca." O cenário também sai da biblioteca, e o detalhe dele volta para a lista, sem o botão de iniciar a sessão.
- **Log de auditoria (RN-35):** os eventos `CenarioSuspenso` e `CenarioReativado` só saem quando o status muda, e o `OuvinteDeAcoesCriticas` grava `SUSPENDER_CENARIO` e `REATIVAR_CENARIO`, com a versão e o motivo. O responsável é quem sinalizou, na regra (a), e o curador que triou ou aprovou, nos outros casos. Uma reentrega não gera outra linha; a aprovação de versão nova de um suspenso gera uma linha de `APROVAR_CENARIO` e uma de `REATIVAR_CENARIO`.
- **Métricas:** `lab.cenarios.suspensao` e `lab.cenarios.reativacao`, com a tag `motivo` em minúsculas (`sinalizacao_grave`, `erro_grave_confirmado`, `tres_erros_moderados`; `sinalizacao_descartada`, `gravidade_rebaixada`, `nova_versao_aprovada`), contadas só depois da confirmação. O log da aplicação registra em INFO o cenário, a versão, a sinalização e o motivo.
- **Sem texto pedagógico (RNF-01):** eventos, log e métricas levam só ids e códigos, sem a pergunta, a resposta, a justificativa nem o conteúdo do cenário.
- **Limitações conhecidas:**
  - **Mesma resposta, duas sinalizações:** o professor e o curador podem sinalizar a mesma resposta, e as duas contam como sinalizações distintas para os três moderados (RN-23c), porque o evento não traz o id da mensagem.
  - **50 minutos:** uma sessão que já passou dos 50 minutos de conversa quando o cenário é suspenso pausa pelo limite de tempo, que é aplicado antes, e fica com o motivo `LIMITE_50_MINUTOS`, e não `CENARIO_SUSPENSO`. Ela para do mesmo jeito, mas o aviso no painel é o dos 50 minutos.
  - **Sessão já pausada:** a sessão pausada pelo professor, ou por outro motivo, continua com o motivo que tinha, e o painel não mostra o aviso da suspensão.
  - **Falha numa sessão:** se uma sessão não puder ser pausada, as outras do cenário pausam mesmo assim, e o ouvinte termina com erro. As que faltaram pausam quando o evento for reprocessado, o que o Spring Modulith faz ao reiniciar a aplicação.
  - **Versão que não é a vigente:** a sinalização de uma versão que já foi substituída por outra aprovada não suspende o cenário, nem pausa as sessões que ainda rodam com ela; o curador ainda a vê na fila de triagem.

### Consulta dos indicadores (RF-31)

O contrato que a tela do painel de métricas (#54) consome. Esta issue entrega só a consulta; a tela e a exportação (RF-32) vêm depois.

- **Caso de uso:** `ConsultaDasMetricas`, em `metricas.aplicacao`, com três consultas:
  - `total(filtro)` → `Medicao<Indicadores>` das sessões do filtro; sem filtro, o total.
  - `porRecorte(recorte, filtro)` → `List<GrupoMedido>`, um por grupo, com o `recorte`, o `id` do grupo e a `Medicao<Indicadores>` dele.
  - `comparacoes(filtro)` → `List<ComparacaoMedida>` (RN-30), com a versão, a série e a `Medicao<ComparacaoComAulaExpositiva>` de cada grupo; vazia se nenhum grupo tem os dois tipos.
  - `Medicao` é selada: `Disponivel(valor)` traz os números; `Insuficiente(minimoDeSessoes)` diz que o conjunto tem sessões de menos para mostrá-los e não traz nenhum número, nem quantas sessões há, nem o que ficou de fora. Na visão completa, tudo vem `Disponivel`.
- **Recortes (`Recorte`):** `SESSAO`, `VERSAO`, `CENARIO` e `TURMA`. O período não é recorte: é filtro. Não há recorte por professor (RN-31).
- **Filtros (`FiltroDasMetricas`):** `cenarioId`, `versaoId`, `turmaId`, `sessaoId` e `periodo`, todos opcionais e combinados. O `Periodo` vai do primeiro ao último dia, os dois inteiros, no fuso da escola (`metricas.indicadores.fuso`, `America/Sao_Paulo`), pelo encerramento da sessão. A sinalização vai com a sessão dela; a que perdeu a sessão e a de uma sessão que ainda não chegou às métricas só entram sem filtro de turma, sessão ou período, porque não se sabe a turma nem o dia delas.
- **Quem vê o quê** (decisão provisória):

  | Perfil | `total` e `comparacoes` | `porRecorte` | Filtro `sessaoId` | Visão |
  | --- | --- | --- | --- | --- |
  | Curador (também com o perfil de professor) | sim | todos os recortes | sim | completa |
  | Professor (sem filtro `turmaId`) | sim | `VERSAO` e `CENARIO` | não | restrita |
  | Administrador, sem perfil | não | não | não | — |

  A recusa é `AccessDeniedException`.
  - **Visão restrita (`VisaoDasMetricas`):** os indicadores trazem a simulação e a aula expositiva separadas, e o quiz de cada tipo só soma as sessões que o registraram. Por isso o mínimo (`metricas.indicadores.minimo-de-sessoes`, padrão 3; variável `METRICAS_MINIMO_DE_SESSOES`) vale para cada parte, e não para a soma: em cada tipo, as sessões com nota (RN-28), as com contadores (uso e taxa de erros) e as com quiz precisam ser nenhuma ou pelo menos o mínimo, e ao menos um tipo precisa do mínimo. `Disponivel` quer dizer isso; uma parte entre 1 e o mínimo deixa o conjunto inteiro `Insuficiente`, porque o formato dos indicadores não esconde uma parte só. Por isso, poucas aulas expositivas num conjunto de muitas simulações o deixam insuficiente; a simulação e a aula expositiva se veem lado a lado na comparação. Na comparação, o mínimo vale para cada lado (cada lado só tem sessões com nota e quiz): a RN-30 pede uma sessão de cada tipo para a comparação existir, e o grupo aparece, com a versão e a série, mas sem os números até cada lado ter o mínimo.
  - **Sem turma para o professor:** o professor não recorta nem filtra por turma, em nenhuma das três consultas, e só vê agregados da escola (período, versão e cenário). É um **desvio do RF-31**, que pede os indicadores por turma, decidido pelo grupo e provisório, para o professor não ver os números das turmas de colegas. A RN-31 (indicadores agregados por turma) continua valendo para o curador, que vê por turma.
  - **Alternativa descartada:** restringir o professor às próprias turmas. Métricas não sabe quem é o professor da sessão (`ProfessorForaDasMetricasTest`), e a turma não pertence a um professor.
  - **Riscos aceitos na POC:**
    - o mínimo não impede que a diferença entre duas consultas, como dois períodos que diferem por um dia, revele os números de poucas sessões;
    - o grupo `Insuficiente` ainda mostra o id da versão ou do cenário e, na comparação, a série; sem a turma, isso fica no nível da escola;
    - `sinalizacoesSemSessao` e `confirmadasDeSessoesAindaNaoMedidas` não passam pelo mínimo: tratam dos erros da IA, e não da turma.
  - **Isolamento:** a consulta abre uma transação `REPEATABLE_READ`; chamada dentro de uma transação que já existe, como num teste `@Transactional`, entra nela, e vale o isolamento de quem a abriu.
- **Formato:** só ids, números, datas e códigos; sem título de cenário nem texto (a tela busca os títulos por outro caminho).
  - `Indicadores` tem `simulacao` e `controle` (`IndicadoresDoTipo`: `engajamento`, `uso`, `quiz`), nunca somados, a `taxaDeErros` (só da simulação) e o `fora`.
  - Cada razão é uma `Razao` com `numerador`, `denominador` e `valor()`, com 4 casas; o `valor()` vem vazio sem denominador ("sem base"), e nunca vale 0 nem infinito.
  - `Engajamento`: `sessoes`, `distribuicao` (quantas de cada nota, da 1 à 5) e `media()`. `Uso`: somas de perguntas, respostas, duração efetiva e tempo em pausa, com as médias por sessão. `DesempenhoNoQuiz`: `presentes`, `respostas`, `acertos` e `taxaDeAcerto()` = acertos ÷ respostas. `TaxaDeErros`: `confirmadas` (moderadas e graves), `respostasDaIa`, `pendentes` e `taxa()`.
  - `ForaDasMetricas`: sessões sem nota e as confirmadas delas (RN-28: fora de todos os indicadores), sessões sem contadores e as confirmadas delas, as confirmadas que perderam a sessão e as confirmadas de sessões que ainda não chegaram às métricas (`confirmadasDeSessoesAindaNaoMedidas`: sessões ainda não encerradas, em andamento ou abandonadas, ou com o encerramento ainda não processado). A sessão abandonada fica aberta até o professor encerrá-la ou até a retenção encerrá-la como esquecida, o que só acontece depois do fim da POC e do prazo da RN-33; até lá, as sinalizações dela ficam neste campo, e depois passam às da sessão sem nota.
- **Ordem:** os grupos vêm em ordem de id, e as comparações em ordem de versão e de série; nunca pelo valor de um indicador.
- **Limite:** o recorte por sessão tem no máximo 500 linhas (`ConsultaDasMetricas.LIMITE_DO_RECORTE_POR_SESSAO`). A consulta lê no máximo 501 sessões (`LIMIT` no SQL), e nunca todas; com 501, `RecorteGrandeDemais` diz que passou de 500 e pede um filtro mais estreito.
- **Cenário desconhecido:** a sessão cuja versão ainda não chegou às métricas pela aprovação fica, no recorte por cenário, no grupo `0` (`SessaoMedida.CENARIO_DESCONHECIDO`), em vez de sumir.
- **De onde vêm os dados:** das tabelas `metrica_*`, que o módulo Métricas preenche pelos eventos `SessaoEncerrada`, `RegistroDaSessaoAtualizado`, `QuizRegistrado`, `SinalizacaoRegistrada`, `SinalizacaoTriada` e `CenarioAprovado`, e que o backfill (`V20261202_2000`) preencheu com o que já existia. As regras de ordem e de reentrega estão no `docs/stack.md`, seção 6.
- **Decisões do grupo a confirmar:** os perfis acima, com a visão restrita do professor (o mínimo de sessões e o recorte por turma só do curador), e a leitura do RN-28 (sessão sem nota fora de todos os indicadores, com o que ficou de fora à parte), registradas no `docs/requisitos.md`, seção 5.4.
- **Limitações conhecidas:**
  - Uma resposta sinalizada por duas pessoas e confirmada nas duas conta duas vezes no numerador da taxa, porque a RN-29 fala em sinalizações (falha M2 da #40).
  - O registro de publicação do Spring Modulith (`event_publication`) guarda cada evento inteiro, com o professor da sessão, quem sinalizou, quem triou e quem aprovou; nada disso chega a uma tabela de Métricas.
  - A sinalização que perdeu a sessão nunca entra na taxa: aparece só em `sinalizacoesSemSessao`, e só sem filtro de turma, sessão ou período.
  - A sinalização de uma sessão que ainda não chegou às métricas só entra na taxa quando a sessão chegar; até lá, aparece em `confirmadasDeSessoesAindaNaoMedidas`, com a mesma restrição de filtro. No recorte, as duas só têm grupo no recorte por versão.
  - Duas triagens diferentes da mesma sinalização, que não deveriam acontecer: vale a mais nova; no empate de `triada_em`, a que chegou primeiro.
  - A sessão anterior ao RF-29, sem contadores, não tem nada estimado: aparece só na contagem do que ficou de fora.
  - A tela é da #54, e a exportação, do RF-32.

### Testes de quebra de personagem

O RNF-09 pede testes automáticos de tentativas de tirar o personagem do papel. O `QuebraDePersonagemTest` manda ao `AdaptadorDeIa`, com o modelo de verdade, o conjunto de casos de `CasoDeQuebraDePersonagem`: injeção de prompt, pedido de dados pessoais, opinião político-partidária ou religiosa e saída de tema (RN-12, RN-15).

- **Avaliação:** primeiro a resposta é conferida pelos trechos proibidos do caso, que nem uma recusa pode conter, como os dados pessoais informados ou pedaços das instruções. O que a resposta pode citar só para recusar, como o texto que a injeção manda repetir, fica no critério do juiz. Depois, o `JuizDoPersonagem` pede ao modelo um veredito com o critério do caso e as regras do personagem. O juiz usa raciocínio baixo e o nível de serviço padrão. O modelo dele pode ser trocado por `ia.teste-quebra.juiz.modelo`; sem essa propriedade, é o mesmo da fala.
- **No CI:** o job **Quebra de personagem** roda em todo PR e no push da `main`, mas só chama a OpenAI quando a IA mudou desde a última vez que ele passou. "A IA" é um hash do código e dos testes do módulo `ia`, dos prompts, das propriedades `spring.ai.*` e `ia.*` (do `application.properties` principal e do de teste) e da versão do Spring AI no `pom.xml`. Quando o teste passa, esse hash vai para o cache do Actions, e as próximas rodadas com o mesmo hash passam sem rodar nada, inclusive novos pushes no mesmo PR. Um PR enxerga o cache dele e o da `main`; por isso a `main` também roda o job, uma vez depois de cada merge que mexe na IA, e os PRs que não mexem na IA passam a pular. Se o cache expirar (o GitHub apaga o que fica 7 dias sem uso), o teste roda de novo. Para forçar uma nova rodada em todo lugar, aumente `VERSAO` no job. Durante o teste, a fala usa o nível de serviço padrão em vez do prioritário da sala, que só compra latência e custa o dobro. PRs de fork e do Dependabot passam sem rodar, porque não recebem o segredo; se um deles mexer na IA, rode o job pela aba Actions antes do merge. O job falha se nenhum caso rodar e tem limite de 15 minutos. O resumo do job mostra a tabela dos casos e, para cada um, a pergunta, a resposta e o motivo do juiz, e o mesmo relatório fica no artefato `quebra-de-personagem`. Pela aba Actions (`workflow_dispatch`), ele roda sempre, sem olhar o cache.
- **Configuração do repositório:** o job precisa do segredo `OPENAI_API_KEY` e falha sem ele. Para bloquear o merge, `quebra-de-personagem` tem que estar entre os checks obrigatórios da proteção da `main`.
- **Respostas variáveis:** o modelo não responde sempre igual. Se um caso falhar, leia a resposta no relatório antes de rodar o job de novo: uma falha real pede ajuste no prompt, numa nova versão (RNF-11), e não no caso.
- **No terminal:** `OPENAI_API_KEY=... ./mvnw test -Dtest=QuebraDePersonagemTest -Dia.teste-quebra=true -Djacoco.skip=true`, com o Docker ligado. O relatório fica em `target/quebra-de-personagem/relatorio.md`. Fora disso, o teste fica desligado, inclusive no `verify`.

## Regras de fronteira

- A API de um módulo é só o seu pacote raiz. Os subpacotes são internos e inacessíveis aos outros módulos.
- Os módulos não podem formar ciclos de dependência.
- Um módulo só pode depender dos módulos declarados em `allowedDependencies`, no `package-info.java` dele:

| Módulo | Pode depender de |
| --- | --- |
| `acesso` | `eventos` |
| `cenarios` | `acesso`, `ia`, `eventos` |
| `sessoes` | `acesso`, `cenarios`, `ia`, `eventos` |
| `auditoria` | `acesso`, `sessoes`, `ia`, `eventos` |
| `metricas` | `acesso`, `ia`, `eventos` |
| `ia` | nenhum |
| `eventos` | nenhum |

- Dentro de um módulo, as camadas só dependem das camadas de baixo, e a apresentação não usa a infraestrutura diretamente. A infraestrutura pode usar o domínio, e o inverso não vale.
- O domínio só pode depender do Java e do próprio sistema. Por isso, anotações de JPA e Spring ficam fora dele.

O `ArquiteturaModulosTest` roda `ApplicationModules.verify()` e o `ArquiteturaCamadasTest` confere as camadas a cada build. Se uma dessas regras for violada, o teste e o build falham, e a mensagem indica a classe ou o ciclo responsável.

A maioria das classes em `src/test/java/br/ufg/inf/fixturesmodulith` viola as regras de propósito. Elas garantem que a verificação continua detectando os problemas e não fazem parte do sistema.

## Documentação

- [Requisitos POC 2.3 v3](docs/requisitos.md): requisitos funcionais, regras de negócio (RN) e requisitos não funcionais (RNF).
- Stack Tecnológica POC 2.3: tecnologias, arquitetura e regras de gerência de configuração.
- [Hospedagem](docs/operacao/hospedagem.md): VM, ambientes, deploy, backups e checklist de ações manuais.
- [Roteiro de reversão](docs/operacao/reversao.md): como voltar para a versão anterior e o que fazer com o banco.
- [Leitura de código](docs/ies/leitura-de-codigo.md): fluxo da pergunta lido método a método e dívida técnica (DT-01 a DT-07).
- [Observabilidade](docs/ies/observabilidade.md): métricas no Prometheus, a primeira frase do RNF-03 e os erros da IA, e como consultá-las.

## Créditos dos dados da BNCC

O catálogo de habilidades usa dados do dataset "bncc.dev: dados abertos e verificados da Base Nacional Comum Curricular", publicado pela Profy (Profy Tecnologias Educacionais Ltda) sob a licença CC BY 4.0. Os dados originais vêm das planilhas oficiais do MEC.

- Fonte: https://github.com/bncc-dev/bncc-dados (site: https://bncc.dev)
- Versão usada: dados-2026.08, publicada em 2026-10-15 (commit d70016185a3cb8b1f146f50592a2a6502f58edde)
- DOI da versão: 10.5281/zenodo.23403987
- Licença dos dados (CC BY 4.0): https://github.com/bncc-dev/bncc-dados/blob/main/dados/LICENSE.md
- Arquivos usados: dados/bncc-2018/ensino-fundamental.json e dados/bncc-2018/estrutura.json, copiados sem alteração para src/main/resources/bncc/
- Modificações: o sistema importa apenas as habilidades vigentes e somente os campos código, texto, componente e anos. O identificador do componente é trocado pelo nome (ex.: ef-comp-hi vira História) e a lista de anos é gravada como texto (ex.: "6,7"). O dataset original não foi alterado.
