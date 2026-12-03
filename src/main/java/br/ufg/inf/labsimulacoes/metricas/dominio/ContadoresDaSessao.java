package br.ufg.inf.labsimulacoes.metricas.dominio;

/**
 * Os contadores que Sessões grava no encerramento (RF-29, RN-28). A sessão encerrada antes do RF-29 não os tem, e
 * nada é estimado no lugar deles: ela fica sem este registro.
 *
 * @param perguntasDaTurma as perguntas aceitas, inclusive as de antes de um reinício
 * @param respostasDaIa as respostas do personagem gravadas, base da taxa de erros (RN-29)
 * @param duracaoEfetivaSeg o tempo de conversa, sem as pausas
 * @param tempoEmPausaSeg a soma das pausas
 */
public record ContadoresDaSessao(
        int perguntasDaTurma, int respostasDaIa, int duracaoEfetivaSeg, int tempoEmPausaSeg) {

    public ContadoresDaSessao {
        if (perguntasDaTurma < 0 || respostasDaIa < 0 || duracaoEfetivaSeg < 0 || tempoEmPausaSeg < 0) {
            throw new IllegalArgumentException("Os contadores e os tempos da sessão não podem ser negativos");
        }
    }
}
