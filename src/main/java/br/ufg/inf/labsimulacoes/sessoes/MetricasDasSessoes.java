package br.ufg.inf.labsimulacoes.sessoes;

/**
 * Nomes das métricas do módulo que ficam visíveis fora dele, como no dashboard do Grafana (issue #121). Os nomes estão
 * no Micrometer; no Prometheus, os pontos viram sublinhados.
 */
public final class MetricasDasSessoes {

    /**
     * Timer do envio da pergunta até a primeira frase na tela (RNF-03, issue #120); no Prometheus,
     * {@code simulacao_primeira_frase_seconds}.
     */
    public static final String PRIMEIRA_FRASE = "simulacao.primeira.frase";

    private MetricasDasSessoes() {}
}
