# Observabilidade com Prometheus

**Métrica de latência e de erros da conversa com o personagem, coletada pelo Prometheus**

POC 2.3 · TEMA 09 · IES, etapa 9 · Issue #120 · 03/12/2026 · Grupo 03 · Laboratório de Simulações Conversacionais

## 1. O que foi escolhido

A conversa da turma com o personagem é o fluxo que a aula sente: se a primeira frase demora, a turma perde o fio. O RNF-03 pede a primeira frase aprovada na tela em até 3 s em 95% das perguntas. Por isso a métrica principal mede esse tempo, e uma segunda conta as chamadas à IA que falharam.

| Métrica no Prometheus | Tipo | O que mede | Tags |
| --- | --- | --- | --- |
| `simulacao_primeira_frase_seconds` | Timer com histograma (`_bucket`, `_count`, `_sum`) | Do envio da pergunta até a primeira frase aprovada sair pelo canal da resposta | nenhuma; os buckets são 0,5; 1; 1,5; 2; 2,5; **3**; 4; 5; 7,5 e 10 s |
| `simulacao_ia_erros_total` | Counter | Chamadas à IA que falharam | `operacao` (`fala`, `moderacao`, `sugestao`, `sugestao-de-quiz`) e `motivo` (`provedor`, `resposta-vazia`, `sem-roteiro`, `sem-quiz`) |

As duas ficam no código assim:

- o Timer é `simulacao.primeira.frase`, em `PrimeiraFraseNaTela` (módulo Sessões);
- o Counter é `simulacao.ia.erros`, em `ChamadasAoProvedor` (módulo Adaptador de IA), registrado uma vez para cada combinação válida.

As métricas `lab_*` que já existiam (consumo, custo, etapas da conversa, bloqueios) continuam e também aparecem no Prometheus.

## 2. Sinais cobertos

Dos quatro sinais de ouro (Golden Signals), esta etapa cobre os dois que o RNF-03 e a operação da aula pedem:

| Sinal | Como aparece |
| --- | --- |
| **Latência** | `simulacao_primeira_frase_seconds`: a fração dentro de 3 s e os quantis pelo histograma. |
| **Erros** | `simulacao_ia_erros_total`, por operação e motivo. |
| Tráfego | Só indireto: `simulacao_primeira_frase_seconds_count` (perguntas medidas) e `http_server_requests_seconds_count`. |
| Saturação | Não coberto por esta etapa. As métricas da JVM e do pool de conexões (`jvm_*`, `hikaricp_*`) já são expostas. |

## 3. Ligação com o RNF-03

O RNF-03 foi medido no spike do E1 e nos ajustes da #80 (`docs/spikes/primeira-frase-aprovada`), de fora da aplicação, do clique até a chegada do primeiro evento `trecho`. A métrica nova mede o mesmo caminho por dentro, continuamente, em toda aula.

**O que a medição cobre:** a conferência da sessão, o bloqueio de dados pessoais, a moderação da pergunta, a gravação, a abertura do canal pelo navegador, a espera da thread, a geração até a primeira frase, a moderação dessa frase e o envio dela pelo canal.

**O que não cobre:** a rede entre o servidor e o navegador, na ida da pergunta e na chegada da frase, e o tempo de o navegador desenhar a frase. Por isso o número do servidor é um pouco otimista em relação ao que a turma vê.

**O que fica fora da conta, como no spike:** a resposta bloqueada antes da primeira frase, a falha, a pergunta descartada por dado pessoal e a tela fechada antes da primeira frase. O "tentar de novo" e a reconexão não geram medição: só a primeira resposta de cada pergunta conta.

**O que conta como erro:**

- a falha do provedor, antes ou no meio do stream;
- a falha da moderação, contada uma vez só, como moderação;
- a resposta sem conteúdo.

Não contam o erro de quem recebe os trechos, como a tela que fechou, o dado pessoal e a sugestão desligada, porque nenhum deles é falha da IA.

## 4. Como consultar

A interface do Prometheus fica em <http://127.0.0.1:9090> no ambiente local. As consultas abaixo usam janelas de 1 hora; troque o `[1h]` pelo período da aula.

**Fração das primeiras frases em até 3 s** (a meta do RNF-03 é pelo menos 0,95):

```promql
sum(rate(simulacao_primeira_frase_seconds_bucket{le="3.0"}[1h]))
  / sum(rate(simulacao_primeira_frase_seconds_count[1h]))
```

**Desde a subida da aplicação**, sem janela:

```promql
simulacao_primeira_frase_seconds_bucket{le="3.0"} / simulacao_primeira_frase_seconds_count
```

**95º percentil estimado pelo histograma:**

```promql
histogram_quantile(0.95, sum by (le) (rate(simulacao_primeira_frase_seconds_bucket[1h])))
```

**Erros nas chamadas à IA, por operação e motivo:**

```promql
sum by (operacao, motivo) (increase(simulacao_ia_erros_total[1h]))
```

**Taxa de erros por segundo:**

```promql
sum(rate(simulacao_ia_erros_total[5m]))
```

Os contadores recomeçam a cada subida da aplicação; o `rate` e o `increase` do Prometheus já tratam esse recomeço.

## 5. Exposição segura

As métricas não trazem nenhum id de sessão, professor ou turma, nem texto (RNF-01). O `ExposicaoDasMetricasTest` confere isso depois de uma conversa de verdade pela tela.

O caminho até as métricas fica fechado em três camadas:

- **Porta de gerenciamento:** o Actuator atende numa porta própria, a 8081 (`management.server.port`). Nenhum compose publica essa porta, e só a rede do compose a alcança. No perfil prod, a porta vem do `application-prod.properties`; no ambiente local com Docker, do `docker-compose.yml` (`MANAGEMENT_SERVER_PORT`).
- **Spring Security:** o `/actuator/prometheus` só é liberado sem login quando a requisição chega pela porta de gerenciamento. Pela porta da aplicação, qualquer endpoint do Actuator além do `health` é recusado, mesmo com login.
- **Caddy:** no ambiente publicado, o Caddy só leva `/actuator/health` até a 8081, reescrito para esse caminho exato. Todo o resto do `/actuator` responde 404.

**Limitação fora do Docker:** rodando a aplicação direto na máquina, sem o `docker-compose.yml`, não existe a porta 8081. Nesse caso o Actuator divide a porta 8080 com a aplicação, e o `/actuator/prometheus` é recusado. Para ver as métricas, use o compose, ou defina `MANAGEMENT_SERVER_PORT=8081` ao subir.

## 6. Onde roda

| Ambiente | Prometheus | Interface | Alvo |
| --- | --- | --- | --- |
| Local | `docker-compose.yml` | `127.0.0.1:${PROMETHEUS_PORT:-9090}` | `app:8081` |
| VM (homologação e piloto) | `infra/docker-compose.yml`, um por ambiente | `127.0.0.1` da VM, `PROMETHEUS_PORT` do ambiente (9090 e 9091) | `app:8081`, pela rede interna |

Os dois usam a imagem `prom/prometheus:v3.13.3` e o mesmo `infra/prometheus/prometheus.yml`:

- `scrape_interval` de 15 s;
- job `aplicacao`;
- `metrics_path: /actuator/prometheus`.

Os dados ficam 15 dias, no máximo 1 GB, num volume próprio.

**Ver a interface da VM** por túnel SSH, da sua máquina, trocando o usuário e o endereço da VM:

```
ssh -N -L 9090:127.0.0.1:9090 USUARIO@VM      # homologação; no piloto, 9091:127.0.0.1:9091
```

Depois, abra <http://127.0.0.1:9090>. A porta da interface nunca fica aberta para a internet: ela só escuta em `127.0.0.1` da VM.

Na VM, o Prometheus é recriado a cada deploy e reversão, depois que a aplicação fica saudável ([hospedagem](../operacao/hospedagem.md)). A recriação (`--force-recreate`) é o que faz ele ler o `prometheus.yml` da versão implantada, que o deploy troca por um arquivo novo. Se ele não subir, a aplicação continua no ar, a falha fica no `historico-deploys.log` do ambiente e o job do GitHub Actions mostra um aviso no resumo.

Os dois ambientes dividem a mesma VM, então o piloto usa `PROMETHEUS_PORT=9091`. O `provision.sh` já deixa esse valor no `.env` do piloto, inclusive num `.env` antigo sem a variável, e mantém uma porta trocada à mão para outro valor.

## 7. Dashboard no Grafana

Issue #121. O `docker compose up` sobe o Grafana com a fonte de dados do Prometheus e o dashboard **Laboratório · Conversa com o personagem** já prontos, sem configuração manual. Ele abre na tela inicial do Grafana, em <http://127.0.0.1:3000>, com o usuário `admin` e a senha local `lab_local`; o `.env` troca os dois (`GRAFANA_USUARIO`, `GRAFANA_SENHA`) e a porta (`GRAFANA_PORT`).

| Painel | Consulta | Para quê |
| --- | --- | --- |
| Primeiras frases em até 3 s | `sum(increase(simulacao_primeira_frase_seconds_bucket{le="3.0"}[$__range])) / sum(increase(simulacao_primeira_frase_seconds_count[$__range]))` | A meta do RNF-03 (pelo menos 95%) no período escolhido; verde a partir de 95%. |
| p95 da primeira frase | `histogram_quantile(0.95, sum by (le) (increase(simulacao_primeira_frase_seconds_bucket[$__range])))` | O 95º percentil do período; vermelho acima de 3 s. |
| Respostas no período | `round(sum(increase(simulacao_primeira_frase_seconds_count[$__range])))` | Quantas perguntas tiveram a primeira frase medida. |
| Erros da IA no período | `round(sum(increase(simulacao_ia_erros_total[$__range])))` | Chamadas à IA que falharam. |
| Latência da primeira frase (p50 e p95) | `histogram_quantile(0.50 \| 0.95, sum by (le) (rate(simulacao_primeira_frase_seconds_bucket[$__rate_interval])))` | **Latência** ao longo do tempo, com a linha tracejada vermelha na meta de 3 s. |
| Erros da IA por minuto | `sum by (operacao, motivo) (rate(simulacao_ia_erros_total[5m])) * 60`, só com as combinações que tiveram erro no período | **Erros**: taxa em erros por minuto, média móvel de 5 min, empilhada por operação e motivo. Uma janela curta faria um único erro aparecer como pico de vários por minuto. |
| Respostas por minuto (tráfego) | `sum(rate(simulacao_primeira_frase_seconds_count[$__rate_interval])) * 60` | **Tráfego** da conversa. |

Os quantis são estimados pelo histograma, então ficam entre dois limites dos buckets (por exemplo, entre 2,5 s e 3 s). O `$__range` dos quatro números do topo segue o período escolhido no canto do dashboard.

**Onde fica:**

- a fonte de dados, em `infra/grafana/provisioning/datasources/prometheus.yml`, com o uid fixo `prometheus`, que o dashboard referencia;
- o dashboard, em `infra/grafana/provisioning/dashboards/conversa.json`, carregado pelo `dashboards.yml` da mesma pasta.

O dashboard é só de leitura na interface. Para mudar um painel, edite o JSON e reinicie o Grafana (`docker compose restart grafana`). O `DashboardDoGrafanaTest` confere que o JSON abre, que todo painel usa a fonte provisionada e que as consultas só usam métricas que a aplicação publica, então renomear o Timer ou o Counter no código quebra o teste antes de quebrar o dashboard.

**Escopo:** o Grafana roda só no ambiente local. Na VM, o Prometheus de cada ambiente continua acessível pelo túnel SSH da seção 6.

**Gerar tráfego de teste**, sem chave da OpenAI e sem custo, com os scripts de `scripts/observabilidade/`:

```
python3 scripts/observabilidade/provedor-falso.py &          # provedor compatível com a OpenAI na porta 8099
docker compose -f docker-compose.yml -f scripts/observabilidade/compose-provedor-falso.yml up -d app
python3 scripts/observabilidade/trafego-de-aula.py 3 35      # 3 aulas em paralelo, 35 perguntas cada
docker compose up -d app                                     # volta a aplicação ao provedor de verdade
```

O gerador entra como a professora de exemplo, abre as aulas nas turmas livres e faz as perguntas pela mesma rota da tela de projeção, de 8 a 25 s entre uma e outra; na falha, tenta de novo como o botão da tela. O provedor falso sorteia quando chega a primeira palavra (70% entre 0,4 e 1,8 s, 22% entre 1,8 e 2,8 s e 8% entre 3 e 5 s) e falha 5% das gerações. **Os números do dashboard medem de verdade o caminho da aplicação, mas o tempo do provedor é o sorteado**: servem para mostrar o dashboard funcionando, não para dizer se a OpenAI cumpre o RNF-03.

**Prints com dados reais**, em `docs/ies/grafana/`, de 3 aulas com 35 perguntas cada (105 respostas, 03/12/2026, das 18:17 às 18:31):

| Print | O que mostra |
| --- | --- |
| [Visão geral](grafana/1-visao-geral.jpg) | O dashboard inteiro no período das aulas. |
| [Latência](grafana/2-latencia-e-meta.jpg) | Os números do topo e o p50 e o p95 com a linha da meta de 3 s. |
| [Erros e tráfego](grafana/3-erros-e-trafego.jpg) | A taxa de erros da IA (só `fala · provedor`, as falhas sorteadas) e as respostas por minuto. |

Leitura: 88% das primeiras frases chegaram em até 3 s, com p95 de 4 s, abaixo da meta de 95%, como esperado com os 8% de atrasos longos que o provedor falso sorteia. Os 7 erros da IA foram falhas sorteadas do provedor; todas as perguntas foram respondidas no "tentar de novo".
