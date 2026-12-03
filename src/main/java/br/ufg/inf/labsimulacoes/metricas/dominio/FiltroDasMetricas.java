package br.ufg.inf.labsimulacoes.metricas.dominio;

/**
 * Os filtros da consulta dos indicadores (RF-31), opcionais e combinados: cada um que vier restringe as sessões. Sem
 * nenhum, é o total. Não há filtro por professor (RN-31).
 *
 * <p>A sinalização segue a sessão dela: entra se a sessão entra. A que perdeu a sessão, e a de uma sessão que ainda
 * não chegou às métricas, só entram quando o filtro não depende da sessão (sem turma, sem sessão e sem período),
 * porque não se sabe a turma nem o dia delas.
 *
 * @param cenarioId só as sessões das versões deste cenário, ou {@code null}
 * @param versaoId só as sessões desta versão, ou {@code null}
 * @param turmaId só as sessões desta turma, ou {@code null}
 * @param sessaoId só esta sessão, ou {@code null}; só o curador filtra por sessão
 * @param periodo só as sessões encerradas nestes dias, no fuso da escola, ou {@code null}
 */
public record FiltroDasMetricas(Long cenarioId, Long versaoId, Long turmaId, Long sessaoId, Periodo periodo) {

    /** Sem filtro: o total. */
    public static FiltroDasMetricas nenhum() {
        return new FiltroDasMetricas(null, null, null, null, null);
    }

    public static FiltroDasMetricas doPeriodo(Periodo periodo) {
        return new FiltroDasMetricas(null, null, null, null, periodo);
    }

    /**
     * Se entram as sinalizações sem uma sessão nas métricas (a que perdeu a sessão e a de sessão ainda não medida): só
     * quando nada no filtro depende da sessão delas.
     */
    public boolean aceitaSinalizacaoSemSessao() {
        return turmaId == null && sessaoId == null && periodo == null;
    }
}
