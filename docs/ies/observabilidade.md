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

Na VM, o Prometheus sobe a cada deploy e reversão, depois da aplicação ([hospedagem](../operacao/hospedagem.md)). Os dois ambientes dividem a mesma VM, então o piloto precisa de `PROMETHEUS_PORT=9091` no `.env`; sem isso, o Prometheus do piloto não sobe, mas a aplicação sim.
