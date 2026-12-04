# Análise estática: SonarCloud antes e depois das refatorações

**Comparação da análise do SonarCloud antes e depois das refatorações das etapas 3 e 7**

POC 2.3 · TEMA 09 · IES, etapas 3 e 7 · Issue #122 · 04/12/2026 · Grupo 03 · Laboratório de Simulações Conversacionais

> Os números vêm do projeto `lab-simulacoes-conversacionais_lab-simulacoes-conversacionais` no SonarCloud, branch `main`, visão *Overall Code*. Os horários estão em horário de Brasília (UTC−3), como nos prints.

## 1. As duas análises

| | Antes | Depois |
| --- | --- | --- |
| Análise | 03/12/2026 15:29 | 03/12/2026 20:08 |
| Commit da `main` | `b8e1c71` (#140, deploy na AWS) | `99f7adc` (#153, refatoração do front) |
| Versão no Sonar | 0.4.0-SNAPSHOT | 1.0.0 |
| Linhas de código (ncloc) | 17.068 | 21.683 |

**Antes** é a última análise da `main` antes do primeiro PR de refatoração (#143, que entrou às 15:41). **Depois** é a análise da `main` com os quatro PRs de refatoração já mergeados: #143 (#117), #144 (#118), #145 (#119) e #153 (#116).

## 2. Tabela antes x depois

| Métrica | Antes | Depois | Variação |
| --- | ---: | ---: | ---: |
| Code smells | 15 | 19 | +4 |
| Dívida técnica (tempo) | 2h42min | 3h20min | +38min |
| Duplicação | 0,0% | 0,0% | 0 |
| Cobertura | 96,0% | 95,9% | −0,1 p.p. |
| Bugs | 0 | 3 | +3 |
| Vulnerabilidades | 0 | 0 | 0 |
| Security hotspots | 0 | 0 | 0 |

À primeira vista o projeto piorou, mas a tabela mistura três coisas: o que as refatorações resolveram, o que a refatoração do front passou a mostrar (o front entrou na análise) e o que as features mergeadas no mesmo intervalo trouxeram. A seção 3 separa cada parte.

**Só as refatorações, no código que o Sonar já analisava (Java):** code smells de 15 para 9 (−40%) e dívida de 2h42min para 2h00min (−42min), com a cobertura parada em 95,8% nas três análises.

## 3. De onde vem cada variação

Cada linha abaixo é uma análise da `main` entre o antes e o depois. A soma fecha a tabela da seção 2.

| PR | Tipo | Code smells | Dívida | Bugs | Cobertura |
| --- | --- | ---: | ---: | ---: | ---: |
| #143 (#117) Extrair Classe em `ChamadasAoProvedor.gerar` | refatoração | 0 | 0 | 0 | 96,0% |
| #146 (#54) Painel de métricas e exportação | feature | 0 | 0 | 0 | 95,8% |
| #144 (#118) Extrair Método em `TriagemController` e `RevisaoDaConversaController` | refatoração | −4 | −22min | 0 | 95,8% |
| #145 (#119) Renomear Campo e Introduzir Objeto Parâmetro em cenários | refatoração | −2 | −20min | 0 | 95,8% |
| #149 (#55) Acessibilidade WCAG 2.1 AA | feature | +2 | +40min | 0 | 95,9% |
| #150, #154, #138, #155 (hotfix, docs e versão) | outros | 0 | 0 | 0 | 95,9% |
| #153 (#116) Refatoração do front | refatoração + escopo | +8 | +40min | +3 | 95,9% |
| **Total** | | **+4** | **+38min** | **+3** | **−0,1 p.p.** |

### 3.1. Code smells e dívida técnica

- **#144 (#118), −4 smells e −22min.** Resolveu os quatro smells abertos nos módulos de auditoria e sinalizações: três `java:S3516` ("método que sempre devolve o mesmo valor", 4min cada) em `TriagemController.confirmar`, `RevisaoDaConversaController.sinalizacaoNaAula` e `sinalizarNaAula`, com **Extrair Método** e um único `return` por handler; e um `java:S1845` (10min) no campo `DATA` de `SessaoNaTela`, que só diferia de `data` pelas maiúsculas.
- **#145 (#119), −2 smells e −20min.** **Renomear Campo** em `HabilidadeBncc`: as constantes `CODIGO` e `ETAPA` viraram `FORMATO_DO_CODIGO` e `FORMATO_DA_ETAPA`, o que fecha dois `java:S1845` (10min cada). O **Introduzir Objeto Parâmetro** em `CenariosController.editor` não mexe na contagem: o método tinha 5 parâmetros, e a regra do Sonar para lista longa (`java:S107`) só dispara a partir de 8.
- **#143 (#117), nenhuma variação.** A refatoração atacou *Primitive Obsession* (o `boolean[]` mutável capturado pela lambda) e a regra "parar a observação uma vez só" repetida em quatro pontos de `gerar`. Nenhum dos dois é regra do perfil do Sonar, então a melhora não aparece nos números. O único smell aberto na classe (`java:S1845` no campo `erros`, vindo do #142) ficou fora do escopo do PR e continua aberto.
- **#149 (#55), +2 smells e +40min.** Duas expressões regulares com desempenho super-linear (`java:S8786`, 20min cada) nos testes novos `AcessibilidadeDasTelasTest` e `ContrasteDasCoresTest`. É código de teste, que não roda em produção.
- **#153 (#116), +8 smells e +40min.** O PR passou a incluir os templates Thymeleaf, `static/js` e `static/css` em `sonar.sources`, para a duplicação do front aparecer no SonarCloud. Foi a primeira análise com HTML, JavaScript e CSS (o Sonar registrou o evento "Use 'Sonar way core'" para `js`, `web` e `css`). Os 8 smells (5min cada) já existiam no front e só passaram a ser contados: o Sonar data cada um pelo `git blame`, de novembro, antes da refatoração.

  | Regra | Onde |
  | --- | --- |
  | `Web:S9379` (atributo `autofocus`) | `login.html`, `sinalizacoes/formulario.html`, `sinalizacoes/na-aula.html`, `sessoes/encerramento.html`, `fragmentos/mensagens.html` |
  | `Web:S6843` (elemento interativo com papel não interativo) | `metricas/painel.html` (2) |
  | `Web:S6845` (`tabindex` em elemento não interativo) | `login.html` |

  O caso de `fragmentos/mensagens.html` mostra o efeito da refatoração: o `autofocus` da mensagem de erro estava copiado em 14 telas e, depois do **Extrair Fragmento**, aparece uma vez só. Se o front já estivesse na análise antes do #153, seriam até 14 ocorrências dessa regra no lugar de uma.

### 3.2. Bugs

- **#153 (#116), +3 bugs.** Também já existiam e só passaram a ser analisados: `css:S4656` (propriedade `box-shadow` duplicada em `app.css`, de 14/11) e dois `Web:S7930` (ids `modo-teste` e `modo-teste-titulo` repetidos em `curadoria/teste.html`, de 23/11). Nenhum bug novo no Java.

### 3.3. Duplicação

Ficou em 0,0% nas duas análises. No Java não havia bloco duplicado no tamanho mínimo do Sonar. No front, o #153 mediu a duplicação localmente com blocos de 5 ou mais linhas iguais e baixou de 217 para 100 linhas (5,6% para 2,6%), mas o Sonar só conta um bloco duplicado a partir de cerca de 100 tokens seguidos em 10 linhas. Os blocos que sobraram são menores que isso, então o SonarCloud não os mostra. Como o front só entrou na análise com o próprio #153, não há medição do Sonar para o front antes da refatoração; a comparação do front fica com a medição local do PR.

### 3.4. Cobertura

As refatorações não mudaram a cobertura: as análises de #143, #144 e #145 ficaram em 96,0%, 95,8% e 95,8%, iguais às análises anteriores a cada uma. A queda de 96,0% para 95,8% veio do #146 (#54, painel de métricas), que entrou entre #143 e #144; o #149 (#55) subiu para 95,9%. No total: 7.202 de 7.402 linhas cobertas (200 sem cobertura) antes, 7.404 de 7.609 (205 sem cobertura) depois. O front fica fora da cobertura (`sonar.coverage.exclusions`), porque só o Java é medido pelo JaCoCo.

### 3.5. Vulnerabilidades e security hotspots

Zero nas duas análises, inclusive depois de o front entrar na análise.

## 4. O que ficou para depois

Dos 19 code smells de hoje, 8 são do front (seção 3.1), 5 são regex super-lineares em testes (`java:S8786`), 4 são nomes que só diferem pelas maiúsculas (`java:S1845`: `DadosDeExemplo.usuarios` e `turmas`, `ChamadasAoProvedor.erros`, `EstadosNoRedis.chave`) e 2 são testes sem asserção (`java:S2699`). Os 3 bugs são do front. Todos são correções pequenas (5 a 20min cada) e candidatos para a próxima rodada.

## 5. Visão do resumo do SonarCloud

O resumo do projeto (print `depois-0`) usa o modo *Multi-Quality Rule* do SonarCloud, que conta issues por qualidade de software afetada: **16 de confiabilidade e 16 de manutenibilidade** na análise de depois (3 e 12 na de antes). Uma mesma issue pode afetar mais de uma qualidade, então esses números não batem com bugs e code smells. A tabela da seção 2 usa as métricas clássicas (code smells, bugs, vulnerabilidades), que são as pedidas na issue e aparecem no gráfico de Activity com a marca *Deprecated*.

## 6. Prints

Os prints do **antes** são do gráfico de Activity do SonarCloud com o cursor na análise de 15:29 (não existe tela de resumo para uma análise antiga). Os do **depois** são do resumo da `main` e do mesmo gráfico na análise de 20:08.

### Antes (03/12/2026 15:29, `b8e1c71`)

![Code smells, bugs e vulnerabilidades antes](sonarcloud/antes-1-smells-bugs-vulnerabilidades.jpg)

![Dívida técnica antes](sonarcloud/antes-2-divida-tecnica.jpg)

![Cobertura antes](sonarcloud/antes-3-cobertura.jpg)

![Duplicação antes](sonarcloud/antes-4-duplicacao.jpg)

![Security hotspots antes](sonarcloud/antes-5-security-hotspots.jpg)

### Depois (03/12/2026 20:08, `99f7adc`, versão 1.0.0)

![Resumo da main depois](sonarcloud/depois-0-resumo-main.jpg)

![Code smells, bugs e vulnerabilidades depois](sonarcloud/depois-1-smells-bugs-vulnerabilidades.jpg)

![Dívida técnica depois](sonarcloud/depois-2-divida-tecnica.jpg)

![Cobertura depois](sonarcloud/depois-3-cobertura.jpg)

![Duplicação depois](sonarcloud/depois-4-duplicacao.jpg)
