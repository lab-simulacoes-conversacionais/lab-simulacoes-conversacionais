# Stack Tecnológica — POC 2.3 · Tema 09

**Definição preliminar para a construção da POC**

Versão 1.0 · 09/10/2026 · Grupo 09 · Laboratório de Simulações Conversacionais

## 1. Visão geral

A POC será uma **aplicação web única em Java**, organizada em módulos e implantada como um só serviço com a integração de IA **isolada em um adaptador** para permitir trocar de provedor sem reescrever as regras de negócio.

## 2. Tecnologias

| Camada | Tecnologia | Por que | Requisitos |
| --- | --- | --- | --- |
| Linguagem | Java 21 (LTS) | Exigência da disciplina; versão de suporte longo. | — |
| Framework | Spring Boot 3 + Spring Modulith | Padrão em Java; organiza o sistema nos 6 módulos exigidos. | RNF-11 |
| Integração com IA | Spring AI | Adaptador único para vários provedores, com streaming e moderação. | RNF-02, RNF-03 |
| Interface | Thymeleaf + HTMX | Telas geradas pelo servidor, sem projeto de frontend separado. | RNF-05, RNF-07 |
| Banco de dados | PostgreSQL + Flyway | Relacional, com esquema versionado a cada entrega. | RNF-04, RNF-10 |
| Estado e cache | Redis | Estado da sessão em andamento e cache do catálogo BNCC, com acesso por chave e expiração. | RNF-04, RF-05 |
| Segurança | Spring Security (Argon2/BCrypt) | Login só de profissionais, perfis acumuláveis, expiração de sessão. | RF-01, RF-02, RNF-09 |
| Filtro de conteúdo | Moderação do provedor + regex Java | Bloqueia conteúdo impróprio e dados pessoais antes de exibir/enviar. | RF-21, RF-22 |
| Relatórios | OpenPDF + Commons CSV + Chart.js | Exportação em formatos abertos e gráficos do painel. | RF-31, RF-32 |
| Observabilidade | Actuator + Micrometer + Prometheus | Latência, erros, tokens e custo por sessão; a latência até a primeira frase e os erros da IA vão ao Prometheus pela porta de gerenciamento (8081), que não é publicada ([observabilidade](ies/observabilidade.md)). | RNF-03, RNF-13 |

O **provedor de IA** definido para a POC é a OpenAI. Ele atende ao RN-34, porque os dados enviados pela API não são usados para treinar modelos, e é um dos dois provedores com modelo de moderação integrado ao Spring AI, o que permite usar a mesma conta para gerar as falas e para o filtro de conteúdo (RF-22). O grupo solicita Zero Data Retention; até a aprovação vale a retenção padrão de até 30 dias para monitoramento de abuso. O modelo é escolhido no spike da E1, comparando qualidade em português, latência e custo. Trocar de provedor continua exigindo só configuração (RNF-02).

## 3. Qualidade e entrega

| Item | Ferramenta | Requisitos |
| --- | --- | --- |
| Testes | JUnit 5, Mockito e Testcontainers | RNF-11 |
| Cobertura e análise | JaCoCo (mín. 80%) e SonarCloud | RNF-11 |
| CI/CD | GitHub Actions + Docker | RNF-12 |
| Reversão | Reimplantar a imagem da versão anterior (< 15 min) | RNF-12 |
| Hospedagem | VM Linux com Docker Compose e Caddy (HTTPS automático) | RNF-09, RNF-12, RNF-16 |

### Gerência de configuração

Regras simples para o mês da POC, válidas para todo o grupo.

- **Nada direto na main.** Cada issue tem a sua branch, criada a partir da main, com o nome `numero-descricao` (exemplo: `12-sessao-redis`).
- **PR quando a issue estiver pronta.** A descrição leva `Closes #12` e a revisão é pedida a qualquer outra pessoa do grupo.
- **Merge com CI verde e 1 aprovação.** Usa-se "Squash and merge" e a branch é apagada; a issue fecha sozinha e o cartão vai para Concluído no kanban.
- **Fim de cada semana:** tag da entrega (v0.1.0 na E1, v0.2.0, v0.3.0, v1.0.0 na E4 e v1.1.0 na E5) e implantação no piloto. Se der problema, volta-se para a tag anterior.

As migrations do Flyway são nomeadas com data e hora (`V20261110_1430__descricao.sql`), para que duas branches nunca criem migrations com o mesmo número.

## 4. Arquitetura

A POC segue o estilo de **monólito modular**: um único serviço Spring Boot, implantado como uma imagem Docker, dividido nos seis módulos exigidos pelo RNF-11. Cada módulo tem fronteira própria, verificada automaticamente pelo **Spring Modulith**, e só conversa com os outros pela API pública do módulo ou por eventos de domínio. Essa forma mantém a implantação e a reversão simples durante o mês do piloto e permite extrair um módulo como serviço separado no futuro, se a operação crescer para várias escolas.

### Camadas

Dentro de cada módulo o código é organizado em quatro camadas. A dependência vai sempre de cima para baixo: a apresentação chama a aplicação, que usa o domínio e a infraestrutura. O domínio não depende de framework.

| Camada | Responsabilidade | Tecnologia |
| --- | --- | --- |
| Apresentação | Telas e fragmentos HTML, formulários e envio das respostas da IA em streaming para a tela de projeção. | Spring MVC, Thymeleaf, HTMX (SSE) |
| Aplicação | Casos de uso de cada módulo: abre a transação, verifica o perfil do usuário e aplica as regras de negócio. | Spring Boot, Spring Security |
| Domínio | Entidades, estados e regras de negócio (RN), como as transições do ciclo de vida do cenário e da sessão. | Java 21 |
| Infraestrutura | Repositórios, cache, chamadas ao provedor de IA, tarefas agendadas e publicação de eventos. | JPA/Hibernate, PostgreSQL, Redis, Spring AI |

### Módulos

A tabela mostra o que cada módulo faz e de quem depende. As setas de dependência não formam ciclos, condição que o teste de arquitetura do Spring Modulith verifica a cada build.

| Módulo | Responsabilidade | Depende de | Requisitos |
| --- | --- | --- | --- |
| Acesso | Usuários, perfis acumuláveis, turmas, parâmetros (limite de perguntas, custo diário) e autenticação. | — | RF-01 a RF-04 |
| Cenários | Cenários, versões, vínculo com a BNCC, quiz, curadoria (envio, teste, checklist, decisão), biblioteca, arquivamento e as regras de suspensão e reativação, pelos eventos da Auditoria. | Acesso, Adaptador de IA | RF-05 a RF-13, RF-25, RF-27 |
| Sessões | Sessões em sala, mensagens, controles (pausar, retomar, reiniciar, encerrar), tempo, aplicação do quiz e engajamento. | Acesso, Cenários, Adaptador de IA | RF-14 a RF-20, RF-22, RF-28 a RF-30 |
| Auditoria | Casos de conteúdo bloqueado, sinalizações, triagem e log de ações críticas. Publica as sinalizações e as triagens que suspendem o cenário. | Acesso, Cenários, Sessões, Adaptador de IA | RF-23, RF-24, RF-26 |
| Métricas | Indicadores por sessão, cenário e turma, comparação com sessões de controle, painel e exportação CSV/PDF; alerta de custo diário da IA ao administrador. | Acesso (lê as turmas e os parâmetros), Adaptador de IA (lê o consumo); recebe as sessões, os quizzes, as sinalizações e as versões aprovadas por eventos | RF-31, RF-32, RNF-13 |
| Adaptador de IA | Porta única para o provedor: falas do personagem, sugestão de cenário, moderação, bloqueio de dados pessoais antes do envio, prompts versionados e metadados de cada chamada. | — | RNF-02, RNF-10, RNF-13, RF-21 |

### Regras de dependência e comunicação

Cada módulo expõe apenas o pacote raiz (sua API); os subpacotes internos ficam inacessíveis aos outros módulos. O teste `ApplicationModules.verify()` falha o build se alguém criar um ciclo ou acessar uma classe interna de outro módulo.

- **Chamada direta** pela API do módulo quando quem chama precisa da resposta na hora. Exemplo: Sessões pede a Cenários a versão aprovada vigente antes de iniciar a sessão (RN-01).
- **Evento de domínio** quando outro módulo apenas reage ao que aconteceu. Exemplo: ao encerrar a sessão, Métricas grava os indicadores; ao aprovar um cenário, Auditoria grava o log. Os eventos ficam no registro de publicação do Spring Modulith, no PostgreSQL, e são reprocessados se o ouvinte falhar.

### Eventos de domínio

| Evento | Publicado por | Consumido por | Efeito |
| --- | --- | --- | --- |
| CenarioAprovado | Cenários | Auditoria, Métricas | A Auditoria registra a ação crítica no log (RN-35). Métricas guarda de que cenário é a versão em `metrica_versao`, para o recorte por cenário (RF-31). Toda versão aprovada passa pela aprovação da curadoria, inclusive a versão nova que tira o cenário da suspensão. |
| CenarioDevolvido, CenarioArquivado | Cenários | Auditoria | Registra a ação crítica no log (RN-35). |
| ConteudoBloqueado | Sessões | Auditoria | Abre caso na fila do curador; a sessão já foi pausada (RN-20). |
| SinalizacaoRegistrada | Auditoria | Cenários, Métricas | Cenários guarda a sinalização e refaz as regras de gravidade da versão vigente: a grave do professor suspende o cenário na hora (RN-23a). Métricas guarda em `metrica_sinalizacao` a sessão, a versão e o momento do registro, e cria a sinalização pendente se a triagem ainda não chegou. Leva só ids e códigos, sem a pergunta, a resposta nem a justificativa. |
| SinalizacaoTriada | Auditoria | Cenários, Métricas | Cenários guarda a triagem e refaz as regras: o erro grave confirmado e o terceiro moderado suspendem (RN-23b, RN-23c); o descarte ou o rebaixamento que tira o último motivo reativa (RN-23d). Métricas guarda a decisão, a gravidade final e o momento da triagem, para a taxa de erros (RN-29), e cria a linha ainda sem a sessão se o registro não chegou. Leva a decisão, a gravidade final e a percebida, sem os textos. |
| CenarioSuspenso | Cenários | Sessões, Auditoria | Sessões pausa todas as sessões em andamento do cenário, de qualquer versão, com o motivo `CENARIO_SUSPENSO` (RN-25); a Auditoria registra `SUSPENDER_CENARIO` no log (RN-35). Leva a versão, o responsável e o motivo (`SINALIZACAO_GRAVE`, `ERRO_GRAVE_CONFIRMADO` ou `TRES_ERROS_MODERADOS`). Só sai quando o status muda. |
| CenarioReativado | Cenários | Auditoria | Registra `REATIVAR_CENARIO` no log (RN-35). Sai pela triagem que tira o último motivo (`SINALIZACAO_DESCARTADA`, `GRAVIDADE_REBAIXADA`) ou pela aprovação da versão nova de um suspenso (`NOVA_VERSAO_APROVADA`), na mesma transação do `CenarioAprovado`. As sessões pausadas não são retomadas sozinhas. |
| SessaoEncerrada | Sessões | Métricas | Publicado por `ControlesDaSessao.encerrar` e pela retenção, ao encerrar a sessão esquecida, na mesma transação que grava a nota e os contadores na sessão (RF-29, RN-28): some num rollback e sai uma vez por sessão. Leva `sessaoId`, `versaoId`, `turmaId`, `professorId`, `tipo` (simulação ou controle, RF-30), `engajamento` (1 a 5, nulo sem nota), `perguntasDaTurma`, `respostasDaIa`, `duracaoEfetivaSeg`, `tempoEmPausaSeg`, `iniciadaEm` e `encerradaEm`: só ids, números, datas e o tipo, um valor fixo, sem nenhum texto (RNF-01). Métricas guarda o retrato em `metrica_sessao`, com o momento do encerramento, sem o `professorId` (RN-31), e com a nota nula na sessão sem nota. |
| RegistroDaSessaoAtualizado | Sessões | Métricas | Os contadores de uma sessão já encerrada mudaram: a resposta da IA que chegou depois do encerramento somou 1 (só se de fato somou), ou a retenção calculou os contadores de uma sessão anterior ao RF-29. Sai na mesma transação da mudança e é um retrato completo, lido da linha gravada, sem o professor, com `atualizadoEm` sempre depois de `encerradaEm`. Métricas o grava pelo mesmo upsert do `SessaoEncerrada`; a sessão antiga entra nas métricas por ele. |
| QuizRegistrado | Sessões | Métricas | Publicado por `AplicacaoDoQuiz.registrar`, na mesma transação que grava o resultado do quiz, no registro e na correção, em qualquer estado da sessão (RF-28). Leva o tipo da sessão, os presentes e, por questão aplicada, a posição, as respostas e os acertos, contados pela alternativa correta, que só Sessões conhece; nunca a alternativa. O `registradoEm` cresce a cada registro da mesma sessão. Métricas guarda a soma das questões em `metrica_quiz`. |
| PerfilAlterado, RelatorioExportado | Acesso, Métricas | Auditoria | Registra a ação crítica no log (RN-35). |

## 5. Design dos componentes

### Ciclo de vida do cenário

O status do cenário segue a Figura 3 do documento de requisitos: **Rascunho, Em curadoria, Aprovado, Suspenso e Arquivado**. Cada transição é um método da entidade de domínio que confere as regras antes de mudar o estado e lança erro de negócio quando alguma não é atendida. Assim cada regra tem um teste unitário próprio, sem banco nem tela.

- **Enviar à curadoria** exige vínculo com a BNCC, conteúdo mínimo (RN-02, RN-03) e, a partir da E4, o quiz de 3 a 10 questões ligadas às habilidades do cenário (RN-26), quando `cenarios.quiz.obrigatorio` estiver ligado.
- **Aprovar** exige perfil Curador, autor diferente do curador (RN-05, RN-36) e, a partir da E2, checklist preenchido e pelo menos 5 perguntas de teste (RN-06). A partir da E4, com a mesma exigência ligada, o conteúdo é conferido de novo, com o quiz (RN-26). A versão aprovada passa a ser a vigente e fica imutável (RN-08).
- **Devolver** exige comentário e volta a versão para Rascunho (RN-07).
- **Editar um cenário aprovado** cria uma nova versão em Rascunho; a versão vigente continua valendo em sala até a nova ser aprovada (RN-08).
- **Suspender e reativar** são acionados pelos eventos da Auditoria (RN-23): só o Aprovado é suspenso, e só o Suspenso é reativado. A decisão é refeita a cada sinalização ou triagem a partir das sinalizações da versão vigente, então o cenário só volta a Aprovado quando nenhum motivo restar. A aprovação de uma versão nova também tira o cenário da suspensão (RN-23b). **Arquivar** retira o cenário da biblioteca sem apagar histórico (RN-09).

### Ciclo de vida da sessão

A sessão tem três estados: **Em andamento, Pausada e Encerrada**. A pausa guarda o motivo (manual, conteúdo bloqueado, limite de 50 minutos ou cenário suspenso), porque cada motivo mostra um aviso diferente ao professor. Encerrada é um estado final (RN-19). Reiniciar não muda o estado: marca um ponto de corte, e a tela e o histórico enviado à IA passam a começar dali, enquanto o registro completo continua guardado.

**Encerrar** (RF-29, RN-28) recebe a participação da turma de forma explícita: uma nota de 1 a 5 ou a escolha de não registrá-la. Numa transação só, a sessão é travada, a pausa dos 50 minutos entra se chegou, a pausa aberta é fechada, as perguntas e as respostas são contadas no banco, e um único `UPDATE` grava o status, a data, a nota e os contadores; o evento `SessaoEncerrada` sai na mesma transação. Os tempos ficam em segundos inteiros, com duração efetiva + tempo em pausa = fim − início. A sessão sem nota grava os contadores do mesmo jeito, mas não entra nas métricas; quem aplica a regra é o módulo Métricas, em `SessaoMedida.entraNasMetricas()` (ver Indicadores, abaixo).

- **Resposta tardia da IA:** se a sessão for encerrada enquanto a resposta ainda chega, a resposta é gravada depois e soma 1 em `respostas_ia`, na mesma transação e com a sessão travada, só na sessão que tem contadores. O `SessaoEncerrada` já saiu e não sai de novo; quando o contador de fato soma, sai o `RegistroDaSessaoAtualizado`, com o retrato novo, na mesma transação.
- **Limitações conhecidas:** o visual do modal de encerramento (rádios, foco, setas e Enter) não tem teste automatizado e é conferido à mão no navegador.

**Sessão de controle** (RF-30) é a aula expositiva, sem simulação, que aplica o mesmo quiz para comparação. Ela tem o tipo `CONTROLE` em `sessao.tipo`, escolhido no início e imutável, e segue o mesmo ciclo: começa Em andamento, ligada à versão vigente do cenário, aplica o quiz pelo mesmo caso de uso (RF-28) e é encerrada com a participação da turma (RF-29). A turma continua com uma sessão em andamento, de qualquer tipo (RN-10). As diferenças ficam em métodos da `Sessao`:

- só começa com uma versão que tenha quiz (`VersaoSemQuiz`);
- recusa a pergunta e a resposta (`SessaoSemConversa`), antes do bloqueio de dados pessoais e da moderação, então nada chega ao provedor;
- não pausa nos 50 minutos (RN-17) nem pela suspensão do cenário (RN-25), porque não mostra nada gerado pela IA.

**Comparação com a aula expositiva** (RN-30): o módulo Métricas calcula a comparação a partir das próprias tabelas, em `ComparacaoComAulaExpositiva`, e a série da turma vem do Acesso (`TurmasDaEscola`). Um grupo é a mesma versão do cenário, que define o quiz (o quiz da versão aprovada não muda, RN-08), e a mesma série da turma, comparada sem diferenciar maiúsculas nem espaços. Só entra a sessão encerrada com a nota da participação (RN-28) e com o quiz registrado, e o grupo só aparece com ao menos uma sessão de cada tipo. Cada lado traz o engajamento e o desempenho no quiz, só com ids, números e a série, sem dados do professor (RN-31). A regra fica só em Métricas: Sessões não tem mais uma consulta própria da comparação.

### Indicadores (RF-31)

O módulo Métricas guarda o que precisa em tabelas próprias (`metrica_*`, ver seção 6), alimentadas pelos eventos de Sessões, Auditoria e Cenários, e calcula os indicadores no domínio (`CalculoDosIndicadores`): engajamento, uso (perguntas, respostas, duração efetiva e tempo em pausa), desempenho no quiz (acertos ÷ respostas das questões aplicadas, com os presentes à parte), taxa de erros (RN-29: sinalizações confirmadas moderadas e graves ÷ respostas da IA) e a comparação. A consulta (`ConsultaDasMetricas`) traz uma linha por sessão do filtro e agrega por sessão, versão, cenário ou turma, com filtro de período em dias do fuso da escola, pelo encerramento da sessão. Cada indicador guarda numerador e denominador e não tem valor sem base. Simulação e aula expositiva não se somam, e a taxa de erros é só da simulação.

- **RN-28, ao pé da letra (decisão do grupo a confirmar):** a sessão sem nota fica fora de todos os indicadores, num método só da entidade de domínio (`SessaoMedida.entraNasMetricas()`, com teste unitário próprio). Nada some em silêncio: a consulta devolve à parte (`ForaDasMetricas`) quantas sessões ficaram de fora por falta de nota e quantas sinalizações confirmadas, moderadas e graves, elas tinham, e o mesmo para as sessões com nota e sem contadores.
- **Quem vê o quê (decisão do grupo a confirmar):** o curador vê tudo, inclusive o recorte e o filtro por sessão e o recorte por turma, com a visão completa; o professor vê o total, os recortes por versão e por cenário e a comparação, sem filtro nem recorte por turma (desvio do RF-31, provisório), com a visão restrita (`VisaoDasMetricas`): cada parte de cada conjunto (em cada tipo, as sessões com nota, com contadores e com quiz), e cada lado da comparação, precisa ser nenhuma ou ter o mínimo de sessões (`metricas.indicadores.minimo-de-sessoes`, padrão 3), senão a consulta devolve `Medicao.Insuficiente`, sem números; o administrador não vê. A visão depende só do papel de quem consulta.
- **RN-31:** nenhuma tabela, consulta, tipo ou ordem por professor. Os resultados vêm em ordem de id, nunca pelo valor de um indicador. Testes conferem as colunas, os records, os enums, o SQL e que Métricas não lê as pessoas dos eventos nem os usuários do Acesso.
- **Limitações conhecidas:**
  - Uma resposta sinalizada por duas pessoas e confirmada nas duas conta duas vezes no numerador, porque a RN-29 fala em sinalizações (falha M2 da #40).
  - O registro de publicação do Spring Modulith (`event_publication`) guarda cada evento inteiro, inclusive o professor da sessão, quem sinalizou, quem triou e quem aprovou. Nada disso chega a uma tabela de Métricas.
  - A sinalização que perdeu a sessão nunca entra na taxa: aparece à parte, e só quando o filtro não tem turma, sessão nem período, porque não se sabe a turma nem o dia dela.
  - A sinalização de uma sessão que ainda não chegou a `metrica_sessao` (em andamento, ou com o encerramento ainda não processado) também aparece à parte, com a mesma restrição de filtro, e passa a contar na taxa quando a sessão chegar.
  - A sessão cuja versão ainda não está em `metrica_versao` (a aprovação ainda não chegou às métricas) fica no grupo `0` do recorte por cenário.
  - Duas triagens diferentes da mesma sinalização, que não deveriam acontecer: vale a de `triada_em` mais novo, e no empate fica a que chegou primeiro.
  - A sessão encerrada antes do RF-29, sem contadores, não tem nada estimado: aparece só como contagem no que ficou de fora, como sessão sem nota, porque também não tem nota. Quando a retenção calcula os contadores dela, eles chegam às métricas, mas ela continua fora por não ter nota.
  - A tela do painel fica com a #54.

### Exportação de relatórios (RF-32)

- **Rotas:** `GET /metricas/relatorio.csv` e `GET /metricas/relatorio.pdf`, com os filtros do painel na query string (`cenario`, `versao`, `turma`, `sessao`, `inicio` e `fim` em `AAAA-MM-DD`) e o `recorte` opcional (`VERSAO`, `CENARIO` ou `TURMA`). A resposta é um anexo com `Cache-Control: no-store`. `/metricas/**` só abre para o professor e o curador.
- **Conteúdo:** o total do filtro, os grupos do recorte e a comparação com a aula expositiva, lidos da `ConsultaDasMetricas` numa transação só, com as mesmas regras do painel: o que o professor não pode filtrar ou recortar é recusado (403), e o conjunto abaixo do mínimo sai como "dados insuficientes", sem números. O relatório é agregado: o recorte por sessão é recusado (400; `PedidoDoRelatorio`, RN-31). O filtro por sessão continua sendo do curador, como no painel.
- **Formato:** uma linha por indicador (seção, grupo, tipo, indicador, valor), igual nos dois arquivos. O CSV (Commons CSV) segue a RFC 4180, em UTF-8 com BOM, com ponto decimal; o PDF (OpenPDF 3.0, porque a 4.x exige o Java 25) é uma tabela em A4 paisagem, com os números no formato brasileiro. O indicador sem base fica vazio no CSV e com um travessão no PDF.
- **Sem persistir (RNF-14):** o arquivo é gerado em memória a cada pedido. Só a exportação fica guardada, pelo evento `RelatorioExportado` (quem exportou, o formato e os filtros), que a Auditoria grava no log (RN-35). O evento é publicado depois que o arquivo foi gerado, na mesma transação da leitura.

### Adaptador de IA

O módulo define uma **interface própria** (porta) com três operações: responder no papel do personagem, devolvendo a resposta em trechos; sugerir um cenário a partir de tema, componente, ano e habilidades BNCC; e moderar um texto. A implementação usa o ChatClient e o modelo de moderação do Spring AI, e o provedor é escolhido por configuração. Nenhum outro módulo importa classes do Spring AI, o que cumpre o RNF-02.

O **bloqueio de dados pessoais** (RF-21, RN-13) também fica neste módulo, porque o teste do curador está em Cenários, e Cenários não pode depender de Sessões. Ele é a interface `BloqueioDeDadosPessoais`, que usa expressões regulares em Java. Cada caso de uso que envia um texto digitado chama o bloqueio antes de qualquer chamada ao provedor, inclusive a moderação: a pergunta da sala, a pergunta do teste do curador e o tema da sugestão. A porta confere de novo a pergunta e o tema, como segunda barreira. A moderação fica de fora dessa segunda conferência, porque também recebe frases geradas pela IA, que ninguém pode reescrever. O conteúdo do cenário escrito por professores e curadores ainda não passa pelo bloqueio e fica para outra issue.

O **montador de prompt** junta o template versionado (arquivo no repositório) com os dados da versão do cenário na mensagem de sistema. O histórico da sessão vem em seguida, e a pergunta da turma vai sempre em uma mensagem de usuário separada, nunca concatenada às instruções, para reduzir injeção de prompt (RNF-09). Cada chamada devolve provedor, modelo, parâmetros, versão do prompt, tokens, custo e latência, que são gravados com a resposta (RNF-10, RNF-13).

### Fluxo de uma pergunta em sala

1. O professor envia a pergunta digitada pelo painel de controle, por uma requisição HTMX.
2. Sessões lê o estado da sessão no Redis e confere se ela está em andamento, se o limite de perguntas não foi atingido (RN-18) e o tempo decorrido (RN-17).
3. O texto passa pelo bloqueio de dados pessoais do Adaptador de IA, feito com expressões regulares em Java (RN-13). Se houver padrão de e-mail, telefone, CPF ou endereço, nada é enviado nem gravado, a sessão continua em andamento, a pergunta não conta no limite e o professor vê o aviso para reescrever.
4. A pergunta passa pela moderação do provedor (RN-20).
5. A pergunta é gravada no PostgreSQL com autoria "Turma" e o estado da sessão é atualizado no Redis.
6. O Adaptador de IA monta o prompt e chama o provedor em streaming.
7. Os trechos recebidos são agrupados por frase; cada frase é moderada antes de ir para a tela por SSE (RN-20, RNF-03). Se alguma for bloqueada, a resposta não aparece, a sessão pausa e é publicado o evento ConteudoBloqueado.
8. A resposta completa é gravada com seus metadados e as métricas de latência, tokens e custo são registradas no Micrometer (RNF-10, RNF-13).

Fora da conversa, o Micrometer também conta as suspensões e as reativações de cenários, em `lab.cenarios.suspensao` e `lab.cenarios.reativacao`, com a tag `motivo` (RF-25). Os contadores só sobem depois da confirmação da transação e não levam ids nem textos.

O passo 7 concilia o RN-20, que exige filtrar antes de exibir, com o RNF-03, que exige o primeiro trecho em até 3 segundos. Fica definido que a resposta é moderada frase a frase e a exibição começa assim que a primeira frase é aprovada. Na E1, um teste com 30 perguntas de referência mede o tempo até a primeira frase aprovada, com critério de 95% em até 3 segundos. Se o critério não for atingido, o sistema passa a moderar a resposta inteira antes de exibir (as respostas têm no máximo cerca de 120 palavras, RN-16), mostra o aviso "personagem pensando" enquanto isso, e o grupo leva ao PO a revisão da meta do RNF-03.

### Estado da sessão em andamento no Redis

O estado "quente" de cada sessão em andamento fica no **Redis**, em uma chave por sessão: status, motivo da pausa, contador de perguntas, horário de início, tempo acumulado em pausa, ponto de reinício e as últimas mensagens exibidas. Ele é atualizado a cada interação. Se a página for recarregada ou a conexão cair, a tela de projeção é reconstruída a partir dessa chave, sem refazer consultas pesadas no banco (RF-20, RNF-04).

O PostgreSQL continua sendo a **fonte da verdade**: toda pergunta, resposta e evento de pausa é gravado no banco na mesma interação. Se o Redis reiniciar ou a chave sumir, o estado é reconstruído a partir do banco. Por isso o Redis não precisa de persistência em disco, e a chave expira algumas horas depois que a sessão é encerrada ou fica inativa. A regra de uma sessão em andamento por turma (RN-10) continua garantida no PostgreSQL.

O segundo uso do Redis é o **cache do catálogo BNCC** (Spring Cache): são dados de referência, consultados a cada busca e criação de cenário, que só mudam quando o importador roda. O importador limpa o cache ao terminar.

O Redis entra como banco NoSQL de chave e valor porque esses dois casos pedem acesso por chave, baixa latência e expiração automática. Ele não guarda nenhum dado que precise de integridade referencial ou de histórico.

## 6. Persistência de dados

### Como pensar

Antes de escolher tecnologia, fazemos duas perguntas para cada dado do sistema. O objetivo é justificar cada escolha, e não só dizer "usamos PostgreSQL".

- **O que é e como se comporta?** Quem escreve, quem lê, se muda ou é imutável, quanto tempo precisa existir e se é sensível.
- **Onde e em que formato fica melhor?** Tabela relacional, JSON dentro do banco, arquivo, cache etc.

### O que persistir

Os dados se dividem pelos seis módulos da arquitetura (RNF-11).

| Módulo | Dados | Natureza |
| --- | --- | --- |
| Acesso | Usuário, perfis (N:N), turma, parâmetros (limite de perguntas, custo diário). | Cadastral, muda pouco; senha só como hash. |
| Cenários | Cenário, versões, habilidades BNCC vinculadas, fontes, perguntas disparadoras, quiz (questões e alternativas), checklist de curadoria, comentários de devolução, catálogo BNCC, a cópia das sinalizações que decide a suspensão. | Versões aprovadas são imutáveis (RN-08); BNCC é de referência, carregada uma vez e mantida em cache no Redis. |
| Sessões | Sessão (professor, turma, versão), mensagens (pergunta da "Turma" e resposta da IA), eventos de pausa e retomada, contagem do quiz, nº de presentes, nota de engajamento. | Alto volume, append-only; conversas apagadas 90 dias após a POC (RN-33). Estado da sessão em andamento também no Redis. |
| Auditoria | Sinalizações, triagem, log de ações críticas. | Log imutável, nunca apagado (RN-35). |
| Métricas | Retrato de cada sessão encerrada, resultado do quiz somado, situação de cada sinalização e versão de cada cenário (`metrica_*`), de onde os indicadores são calculados. | Derivado dos outros módulos por eventos; precisa sobreviver à exclusão das conversas. |
| Adaptador de IA | Prompts e templates; metadados de cada resposta (provedor, modelo, parâmetros, tokens, custo, latência). | Prompts são artefatos versionados (RNF-11); metadados formam a trilha de rastreabilidade (RNF-10). |

**O que não persistir:** nenhum dado de estudante (RNF-01). Relatórios CSV e PDF são gerados sob demanda; persiste-se só o registro da exportação no log.

### Como persistir

O núcleo é PostgreSQL relacional, com arquivos versionados para prompts e para a carga da BNCC, e Redis para o estado da sessão em andamento e o cache da BNCC.

- **PostgreSQL relacional via JPA/Hibernate.** O sistema tem muitas regras de integridade, e várias podem ser garantidas pelo próprio banco. RN-10 (uma sessão em andamento por turma): índice único parcial `UNIQUE (turma_id) WHERE status = 'EM_ANDAMENTO'`. RN-26 (de 3 a 10 questões com 4 alternativas): validação na aplicação e CHECK onde couber. RN-27 (soma das respostas ≤ presentes): validação de domínio e teste automatizado.
- **Flyway para o esquema.** Cada entrega (E1 a E4) vira um conjunto de migrations, o que aplica o conteúdo de refatoração de banco. Por exemplo, a E4 adiciona o quiz a cenários já aprovados, gerando nova versão (RN-26): cada cenário Aprovado ou Suspenso sem versão nova em curso ganha uma versão em rascunho, cópia da vigente, para o autor cadastrar o quiz. Essa migration sobe junto com a tela de cadastro do quiz.
- **Versionamento de cenário com `cenario` e `cenario_versao`.** A tabela `cenario` guarda a identidade e o status atual; `cenario_versao` guarda um snapshot completo e imutável de cada versão. O conteúdo textual da versão (contexto, limites, fontes) pode ficar em JSONB, o que facilita comparar versões (RF-11). O que serve para filtros e integridade (componente, ano, habilidades BNCC, status) fica em colunas e tabelas relacionais. A sessão aponta para a versão, nunca para o cenário genérico.
- **Log de auditoria append-only.** Tabela sem UPDATE nem DELETE permitidos, por permissão revogada do usuário da aplicação ou por trigger. Opcional: encadear um hash de cada linha com a anterior, tornando adulterações detectáveis.
- **Mensagens com retenção.** Tabela de mensagens com data e um job agendado que apaga após o prazo, registrando cada execução (RNF-15). Particionar por mês é opcional, mas apagar uma partição inteira é barato.
- **Prompts em arquivos versionados no Git.** Templates de prompt em arquivos (YAML ou Markdown) no repositório; cada resposta guarda a versão de prompt usada. É persistência em arquivo e cumpre o RNF-11.
- **BNCC importada de arquivo.** A base oficial do MEC (CSV ou JSON) é carregada por migration de dados ou por um importador, aplicando a parte de arquivos e JSON da disciplina.
- **Redis para estado e cache.** Uma chave por sessão em andamento, com expiração, guarda o estado usado para retomar a aula (RNF-04); o catálogo BNCC fica em cache. Nenhum dado existe só no Redis: tudo pode ser reconstruído a partir do PostgreSQL.

### Modelo de dados

Principais tabelas do PostgreSQL. Todas usam chave primária própria e datas de criação; os nomes seguem o vocabulário do documento de requisitos.

| Tabela | Módulo | Conteúdo principal | Restrições |
| --- | --- | --- | --- |
| `usuario`, `usuario_perfil` | Acesso | Nome, e-mail, hash da senha, ativo; perfis Professor, Curador e Administrador. | E-mail único; um usuário pode ter vários perfis. |
| `turma`, `parametro` | Acesso | Escola, ano/série, turno, rótulo; parâmetros chave e valor. | Sem lista de estudantes (RN-32). |
| `habilidade_bncc` | Cenários | Código, descrição, etapa, ano, componente. | Código oficial como chave. |
| `cenario`, `cenario_versao` | Cenários | Autor, status, versão vigente; número da versão, conteúdo em JSONB, componente, etapa, ano, faixa etária, duração. | Versão aprovada imutável; duração entre 10 e 30 min (RN-17). |
| `versao_habilidade` | Cenários | Ligação entre versão e habilidades BNCC. | Ao menos uma por versão (RN-02). |
| `questao`, `alternativa` | Cenários | Quiz de cada versão (RF-27): enunciado, posição e habilidade BNCC avaliada (`habilidade_codigo`, FK para o catálogo); alternativas com posição, texto e a correta. | Até 10 questões por versão (`ordem` de 1 a 10, única); 4 alternativas e 1 correta, por índice único parcial e trigger adiado para o fim da transação; quiz da versão aprovada imutável (trigger). O mínimo de 3 questões e a habilidade estar entre as da versão ficam no domínio, conferidos no envio e na aprovação (RN-26). |
| `checklist_curadoria`, `devolucao` | Cenários | Itens conferidos e nº de perguntas de teste; comentário do curador. | 5 perguntas de teste (RN-06); comentário obrigatório (RN-07). |
| `sessao` | Sessões | Professor, turma, versão, tipo (simulação ou controle), status, presentes, engajamento e contadores (`perguntas_turma`, `respostas_ia`, `duracao_efetiva_seg`, `tempo_pausa_seg`), gravados no encerramento (RF-29). | Uma em andamento por turma (RN-10); engajamento de 1 a 5 (RN-28); `ck_sessao_engajamento_so_encerrada`: só a sessão encerrada tem engajamento. Os contadores não têm CHECK de preenchimento (ver Decisões sobre retenção). |
| `mensagem`, `evento_sessao` | Sessões | Autoria (Turma ou IA), texto, data; pausas, retomadas e reinícios com motivo. | Mensagens apagadas pela retenção (RN-33). |
| `resposta_ia_meta` | Adaptador de IA | Provedor, modelo, parâmetros, versão do prompt, tokens, custo, latência. | Um registro por resposta da IA (RNF-10). |
| `resultado_quiz` | Sessões | Contagem por alternativa de cada questão aplicada (RF-28): `sessao_id`, `alternativa_id`, `quantidade`, `registrado_em`. Os presentes ficam em `sessao.presentes`. | Uma linha por sessão e alternativa; quantidade ≥ 0; trigger aceita só alternativa do quiz da versão da sessão. Soma ≤ presentes (RN-27) no domínio e nos testes. |
| `sinalizacao` | Auditoria | Pergunta e resposta copiadas, início e professor da sessão, versão, metadados da resposta copiados em JSONB (provedor, modelo, versão do prompt), tipo, gravidade percebida, justificativa, quem sinalizou e com que perfil, status. A gravidade final vem com a triagem (RF-24). | Referências à sessão, à mensagem e aos metadados com `ON DELETE SET NULL`; uma sinalização por pessoa e mensagem. |
| `sinalizacao_do_cenario` | Cenários | Cópia, só com ids e códigos, de cada sinalização recebida por evento: `sinalizacao_id`, `cenario_id`, `cenario_versao_id`, `perfil`, `gravidade_percebida`, `decisao`, `gravidade_final`, `triada_por_id`, `recebida_em`, `triada_em` (RF-25). | `sinalizacao_id` como chave, sem FK para a Auditoria, para o evento entregue de novo não contar duas vezes; `perfil`, gravidades e `decisao` com CHECK dos códigos; `ck_sinalizacao_do_cenario_triagem`: a pendente não tem triagem, a triada tem quem e quando, e só a confirmada tem gravidade final. |
| `log_auditoria` | Auditoria | Usuário, ação, entidade, detalhes em JSONB, data, hash encadeado. | Sem UPDATE e DELETE (RN-35). |
| `execucao_retencao` | Sessões | Data da execução, fim da POC usado, sessões esquecidas encerradas, sessões que receberam os contadores, mensagens apagadas e sessões com falha. | Registro de cada execução depois do prazo do RN-33 (RNF-15). |
| `metrica_sessao` | Métricas | Retrato de cada sessão encerrada: versão, turma, tipo, nota, os quatro contadores, início, encerramento e `atualizado_em`. Sem o professor (RN-31). | Chave `sessao_id`, sem FK para outros módulos; tipo e nota com CHECK; os quatro contadores juntos ou nenhum, não negativos. Índices por turma, versão e encerramento. |
| `metrica_quiz` | Métricas | Resultado do quiz somado sobre as questões aplicadas: presentes, questões, respostas, acertos e `registrado_em`. | Chave `sessao_id`, sem FK; ao menos um presente e uma questão; acertos até as respostas; respostas até presentes × questões (RN-27). |
| `metrica_sinalizacao` | Métricas | Sessão (pode faltar), versão, situação, gravidade final, `registrada_em`, `triada_em` e `atualizado_em`. Sem quem sinalizou, o perfil nem quem triou (RN-31). | Chave `sinalizacao_id`, sem FK; situação e gravidade com CHECK; só a confirmada tem gravidade final; só a triada tem `triada_em`. Índice por sessão. |
| `metrica_versao` | Métricas | Cenário de cada versão aprovada e `atualizado_em`. | Chave `versao_id`, sem FK. |

### Decisões sobre retenção

Os dois pontos vêm do conflito entre a exclusão das conversas (RN-33) e dados que precisam ser mantidos, e ficam definidos assim.

- **Sinalização × retenção.** Ao ser criada, a sinalização copia o texto da resposta sinalizada e da pergunta que a originou, o início e o professor da sessão, a versão do cenário e os metadados da resposta (provedor, modelo, versão do prompt). As referências à mensagem, à sessão e aos metadados são opcionais (`ON DELETE SET NULL`), então a exclusão das conversas não deixa a sinalização órfã nem apaga a evidência usada na triagem.
- **Apagar só as mensagens, e não a sessão.** A retenção apaga as mensagens e mantém a sessão, onde ficam a nota e os contadores das métricas (próximo item), os eventos da sessão, os metadados das respostas, os casos bloqueados e o resultado do quiz, que é dado de métrica. Assim, `evento_sessao`, `caso_bloqueado` e `resultado_quiz`, que apontam para a sessão sem `ON DELETE`, não precisam mudar. A sinalização (RF-23) sobreviveria também à exclusão da sessão, porque copia o que precisa e a referência à sessão fica nula.
- **Métricas × retenção.** Ao encerrar a sessão, o sistema grava nela os contadores de perguntas da turma, respostas da IA, duração efetiva e tempo em pausa (RF-29). A taxa de erros (RN-29) passa a usar a soma das respostas registradas nas sessões de cada versão, e não a contagem de mensagens, e continua correta depois da exclusão das conversas. Antes de apagar mensagens, o job de retenção confere se toda sessão encerrada já tem contadores e os calcula, a partir das mensagens e dos eventos, quando faltarem. Só as mensagens das sessões encerradas são apagadas; a sessão aberta sem registro há mais de 6h ficou esquecida, e a retenção a encerra, sem a nota, antes de apagar.
  - **Garantia só na aplicação.** Não há CHECK exigindo os contadores na sessão encerrada: as sessões encerradas antes do RF-29 continuam com os contadores e a nota nulos, até a retenção calcular os contadores, o resumo delas mostra "Participação não registrada", e elas ficam fora das métricas. Uma restrição `NOT VALID` não resolveria: ela vale para toda linha gravada depois de criada, e recusaria os testes que inserem ou atualizam sessões encerradas direto no banco, sem contadores. Quem garante os contadores é o encerramento, que os grava no mesmo comando que encerra a sessão. No banco, só o engajamento tem CHECK (`ck_sessao_engajamento_so_encerrada`).
  - **A contagem acompanha as respostas gravadas.** A resposta da IA gravada depois do encerramento soma 1 em `respostas_ia`, só na sessão que tem contadores; a sessão anterior ao RF-29 não ganha uma contagem solta.
  - **Tabelas próprias de Métricas (RF-31).** Os indicadores não leem as tabelas dos outros módulos: Métricas guarda o que precisa em `metrica_sessao`, `metrica_quiz`, `metrica_sinalizacao` e `metrica_versao`, alimentadas pelos eventos (seção 4) e sem chave estrangeira para outros módulos. Assim a exclusão das conversas, ou um dia a de uma sessão, não apaga nem trava o indicador, e a taxa de erros usa os contadores, e não as mensagens; um teste de ponta a ponta confere que ela não muda depois da exclusão.
  - **O que já existia antes dos ouvintes.** Um evento publicado antes de existir o ouvinte não foi guardado. A migration `V20261202_2000__backfill_das_metricas.sql` leva às tabelas `metrica_*` as sessões encerradas, os resultados do quiz, as sinalizações e as versões aprovadas que já existiam, com os mesmos valores e o mesmo momento que os eventos levariam. Ela só faz `INSERT … SELECT … ON CONFLICT DO NOTHING`: não sobrescreve o que um ouvinte já gravou, e rodar de novo não muda nada. Ela lê tabelas de outros módulos, como outras migrations; a regra de módulos vale para o código Java. A regra "acerto = contagem da alternativa correta" fica também em SQL, e um teste confronta as duas contas.
  - **Idempotência e ordem de chegada.** Os eventos chegam ao menos uma vez e podem chegar fora de ordem; toda gravação é um upsert pela chave, sem somar nada, e cada tabela tem a sua regra:
    - `metrica_sessao`: os contadores de uma sessão só crescem. Vale o retrato mais novo, ou o do mesmo instante que não diminui nenhum contador, e um valor nulo nunca apaga nota nem contador gravados.
    - `metrica_quiz`: a correção pode diminuir os números, e por isso só o momento decide: o registro mais novo substitui o anterior inteiro, e o mais velho é ignorado.
    - `metrica_sinalizacao`: o registro só completa a sessão e a data do registro; a triagem nunca volta a pendente, e entre duas triagens vale a mais nova.
    - `metrica_versao`: a ligação da versão com o cenário não muda.
    - Uma falha na gravação deixa o evento pendente no registro de publicação, e ele é reprocessado quando a aplicação reinicia.

## 7. Segurança e privacidade

As medidas abaixo aplicam os princípios de privacidade por padrão e de professor no controle em pontos concretos da arquitetura.

- **Nenhum dado de estudante:** turmas sem lista de alunos, autoria genérica "Turma" e bloqueio de padrões de dado pessoal antes de qualquer envio ao provedor (RNF-01, RN-11, RN-13).
- **Autenticação e sessão:** Spring Security com senha em Argon2, expiração da sessão por inatividade, HTTPS em toda a comunicação e proteção CSRF também nas requisições HTMX (RNF-09).
- **Autorização por perfil em cada caso de uso,** incluindo a regra de que ninguém aprova cenário que criou e a visibilidade definida no RN-37 (RN-05, RN-36).
- **Dados enviados ao provedor:** só o cenário, o histórico da sessão e a pergunta digitada (RN-34). Chaves de API ficam em variáveis de ambiente e nos segredos do GitHub, fora do repositório.
- **Injeção de prompt:** instruções do cenário separadas do texto digitado e testes automáticos com tentativas de tirar o personagem do papel (RNF-09).
