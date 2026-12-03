package br.ufg.inf.labsimulacoes.metricas.dominio;

/**
 * Como os indicadores são agrupados (RF-31). O período não é um recorte: é o filtro das sessões ({@link Periodo}),
 * e o total do período é o cálculo sem agrupamento.
 *
 * <p>Não há recorte por professor, nem pode haver: os indicadores não ranqueiam professores (RN-31).
 */
public enum Recorte {
    /** Uma linha por sessão. */
    SESSAO,
    /** Por versão do cenário, como a RN-29 pede para a taxa de erros. */
    VERSAO,
    /** Por cenário, somando as suas versões. */
    CENARIO,
    /** Por turma (RN-31). */
    TURMA
}
