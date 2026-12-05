package br.ufg.inf.labsimulacoes.ia;

/**
 * Nomes das métricas do módulo que ficam visíveis fora dele, como no dashboard do Grafana (issue #121). Os nomes estão
 * no Micrometer; no Prometheus, os pontos viram sublinhados.
 */
public final class MetricasDaIa {

    /** Counter das chamadas à IA que falharam (issue #120); no Prometheus, {@code simulacao_ia_erros_total}. */
    public static final String ERROS = "simulacao.ia.erros";

    private MetricasDaIa() {}
}
