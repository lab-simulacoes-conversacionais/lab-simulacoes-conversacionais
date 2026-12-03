# Leitura de código: o fluxo da pergunta

**Leitura do fluxo da pergunta da turma e levantamento de dívida técnica**

POC 2.3 · TEMA 09 · IES, etapa 2 · Issue #115 · 03/12/2026 · Grupo 03 · Laboratório de Simulações Conversacionais

> Todo arquivo:linha deste documento vale para o commit `6635c16` da `main`. Em outro commit, as linhas podem ter mudado.

## 1. Escopo

O documento lê o caminho de uma pergunta da turma, do envio pelo professor até a resposta do personagem gravada. É o fluxo mais crítico do sistema: passa pelo bloqueio de dados pessoais (RN-13), pela moderação (RN-20), pelo provedor de IA em streaming e pela gravação com metadados (RNF-10, RNF-13), com a meta de tempo do RNF-03.

**Dentro do escopo:**

| Etapa | Onde começa |
| --- | --- |
| Envio da pergunta (HTTP) | `ConversaController.enviarPergunta` ([ConversaController.java:123](https://github.com/lab-simulacoes-conversacionais/lab-simulacoes-conversacionais/blob/6635c16/src/main/java/br/ufg/inf/labsimulacoes/sessoes/apresentacao/ConversaController.java#L123)) |
| Bloqueio de dados pessoais | `BloqueioPorPadroes.exigirSemDadoPessoal` ([BloqueioPorPadroes.java:32](https://github.com/lab-simulacoes-conversacionais/lab-simulacoes-conversacionais/blob/6635c16/src/main/java/br/ufg/inf/labsimulacoes/ia/aplicacao/BloqueioPorPadroes.java#L32)) |
| Moderação da pergunta | `ChamadasAoProvedor.moderar` ([ChamadasAoProvedor.java:156](https://github.com/lab-simulacoes-conversacionais/lab-simulacoes-conversacionais/blob/6635c16/src/main/java/br/ufg/inf/labsimulacoes/ia/aplicacao/ChamadasAoProvedor.java#L156)) |
| Gravação da pergunta | `ConversaDaSessao.gravarPergunta` ([ConversaDaSessao.java:198](https://github.com/lab-simulacoes-conversacionais/lab-simulacoes-conversacionais/blob/6635c16/src/main/java/br/ufg/inf/labsimulacoes/sessoes/aplicacao/ConversaDaSessao.java#L198)) |
| Canal da resposta (SSE) | `ConversaController.resposta` ([ConversaController.java:147](https://github.com/lab-simulacoes-conversacionais/lab-simulacoes-conversacionais/blob/6635c16/src/main/java/br/ufg/inf/labsimulacoes/sessoes/apresentacao/ConversaController.java#L147)) |
| Chamada ao provedor em streaming | `ChamadasAoProvedor.responder` ([ChamadasAoProvedor.java:104](https://github.com/lab-simulacoes-conversacionais/lab-simulacoes-conversacionais/blob/6635c16/src/main/java/br/ufg/inf/labsimulacoes/ia/aplicacao/ChamadasAoProvedor.java#L104)) e `ProvedorSpringAi.conversar` ([ProvedorSpringAi.java:101](https://github.com/lab-simulacoes-conversacionais/lab-simulacoes-conversacionais/blob/6635c16/src/main/java/br/ufg/inf/labsimulacoes/ia/infraestrutura/ProvedorSpringAi.java#L101)) |
| Moderação por frase | `ModeracaoDaResposta.receber` ([ModeracaoDaResposta.java:56](https://github.com/lab-simulacoes-conversacionais/lab-simulacoes-conversacionais/blob/6635c16/src/main/java/br/ufg/inf/labsimulacoes/sessoes/aplicacao/ModeracaoDaResposta.java#L56)) e `AgrupadorDeFrases.acrescentar` ([AgrupadorDeFrases.java:53](https://github.com/lab-simulacoes-conversacionais/lab-simulacoes-conversacionais/blob/6635c16/src/main/java/br/ufg/inf/labsimulacoes/sessoes/dominio/AgrupadorDeFrases.java#L53)) |
| Gravação da resposta | `ChamadasAoProvedor.registrar` ([ChamadasAoProvedor.java:203](https://github.com/lab-simulacoes-conversacionais/lab-simulacoes-conversacionais/blob/6635c16/src/main/java/br/ufg/inf/labsimulacoes/ia/aplicacao/ChamadasAoProvedor.java#L203)) e `ConversaDaSessao.gravarResposta` ([ConversaDaSessao.java:483](https://github.com/lab-simulacoes-conversacionais/lab-simulacoes-conversacionais/blob/6635c16/src/main/java/br/ufg/inf/labsimulacoes/sessoes/aplicacao/ConversaDaSessao.java#L483)) |

A moderação por frase fica no módulo Sessões (`ModeracaoDaResposta` e `AgrupadorDeFrases`), e não no adaptador de IA: o adaptador só entrega os trechos e modera o texto que recebe.

**Fora do escopo:** os controles da sessão (pausar, retomar, encerrar), a retenção, a sinalização, o quiz, o JavaScript da tela de projeção e a montagem do prompt por dentro (`MontadorDePrompt`). Eles aparecem só quando o fluxo passa por eles.

**Como foi lido:** só o código do commit `6635c16`. Quando o javadoc ou a documentação do projeto dizem uma coisa e o código faz outra, isso aparece como achado. Os exemplos usam só nomes de classes, métodos e trechos de código, sem nenhum texto de pergunta, dado pessoal ou chave (RNF-01).

## 2. Técnica: stepwise abstraction

Na stepwise abstraction, o código é lido de baixo para cima. Primeiro vêm os métodos folha, que não chamam outros métodos da mesma classe. Para cada um, escreve-se uma frase sobre o que ele faz de fato. Depois sobe-se para quem os chama, descrevendo-o com as frases já escritas, até chegar ao método que orquestra tudo. A frase do último método é a abstração do trecho inteiro, e ela é comparada com o que a documentação diz que o código deveria fazer.

O caminho contrário, de cima para baixo, lê primeiro o javadoc do método público e tende a confirmar o que ele promete. De baixo para cima, a descrição sai do código, e a diferença para a documentação aparece sozinha.

### 2.1 Exemplo: `AgrupadorDeFrases.acrescentar`

`AgrupadorDeFrases` ([AgrupadorDeFrases.java](https://github.com/lab-simulacoes-conversacionais/lab-simulacoes-conversacionais/blob/6635c16/src/main/java/br/ufg/inf/labsimulacoes/sessoes/dominio/AgrupadorDeFrases.java)) junta os trechos que chegam do modelo em frases, para cada frase ser moderada antes de ir à tela. Lido de baixo para cima, das folhas para o método público:

| Ordem | Método | O que faz |
| --- | --- | --- |
| 1 | `inicioDaPalavra(fim)` (`:161`) | Anda para trás a partir de `fim` enquanto não acha espaço nem abertura (aspas ou parênteses) e devolve a posição em que a palavra começa. |
| 2 | `inicial(letra, inicioDaLetra)` (`:142`) | Diz que a letra é a inicial de um nome quando abre o texto ou vem logo depois de uma abertura, quando a palavra anterior termina em ponto, quando a palavra anterior começa com maiúscula e a letra não é `i`, `v` nem `x`, ou quando a palavra anterior está em `ANTES_DE_INICIAL` (artigos e preposições). |
| 3 | `abreviacaoAntes(ponto)` (`:129`) | Pega a palavra que termina no ponto, em minúsculas. Se for uma letra só, decide por `inicial`; se tiver outro ponto dentro ou estiver em `ABREVIACOES`, diz que é abreviação. |
| 4 | `depoisDosEspacos(inicio)` (`:120`) | Avança sobre os espaços e quebras de linha já recebidos e devolve a posição logo depois deles. |
| 5 | `corteSemPontuacao()` (`:110`) | Procura, de trás para frente a partir de `LIMITE_SEM_PONTUACAO` (300 caracteres, `:36`), o último espaço e corta depois dele; sem espaço, corta nos 300. |
| 6 | `fimDaPrimeiraFrase()` (`:74`) | Percorre o texto pendente. Uma quebra de linha depois de algum texto fecha a frase. Numa pontuação final, pula outras pontuações finais e os fechamentos seguintes; se isso chega ao fim do texto, devolve -1 para esperar o próximo trecho; se vem um espaço e o ponto não é de abreviação (`abreviacaoAntes`), devolve o fim com os espaços (`depoisDosEspacos`). Sem fim e com 300 caracteres ou mais, usa `corteSemPontuacao`; senão devolve -1. |
| 7 | `acrescentar(trecho)` (`:53`) | Junta o trecho ao texto pendente e, enquanto `fimDaPrimeiraFrase` acha um fim, tira a frase do início do pendente e a põe na lista, que devolve na ordem. |

**Abstração do trecho:** `acrescentar` devolve, na ordem, as frases que o novo trecho completou, cortadas depois da pontuação final e dos espaços que a seguem. Pontos de abreviação e de iniciais não contam como fim. Um texto sem pontuação é cortado perto dos 300 caracteres. O resto fica guardado para o próximo trecho.

**Comparação com a documentação:** o javadoc da classe (`:9-31`) descreve as mesmas regras, inclusive o corte no último espaço antes de 300 caracteres. Há uma diferença pequena: o javadoc diz que a frase espera o próximo trecho "enquanto o fim do texto é um ponto" (`:27`), mas o código espera com qualquer pontuação final, ou com um fechamento depois dela, no fim do texto (`depois == tamanho`, `:99`). O comportamento do código é o mais seguro, porque "?" ou "!" no fim do trecho podem ser seguidos de outra pontuação no trecho seguinte; o que fica incompleto é o javadoc. É um exemplo do que a leitura de baixo para cima mostra: a frase sai do código, e a diferença para a documentação aparece na comparação.

As próximas seções aplicam a mesma técnica ao fluxo inteiro, na ordem em que a pergunta passa.
