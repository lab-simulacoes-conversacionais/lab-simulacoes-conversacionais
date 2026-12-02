package br.ufg.inf.labsimulacoes.metricas.dominio;

/**
 * RN-28, ao pé da letra: sem o registro da participação da turma, a sessão não entra nas métricas. Ela fica fora
 * de todos os indicadores (engajamento, uso, quiz, taxa de erros e comparação), mas não some em silêncio: o
 * cálculo a conta em {@link ForaDasMetricas}, com as sinalizações confirmadas que ela tinha.
 *
 * <p>É o único lugar da regra: mudar quem entra nas métricas é mudar este método.
 */
public final class CriterioDasMetricas {

    private CriterioDasMetricas() {}

    /** Se a sessão entra nas métricas: só com a participação da turma registrada (RN-28). */
    public static boolean entra(SessaoMedida sessao) {
        return sessao.engajamento() != null;
    }
}
