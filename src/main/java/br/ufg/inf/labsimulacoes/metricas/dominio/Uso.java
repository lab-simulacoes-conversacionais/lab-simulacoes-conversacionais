package br.ufg.inf.labsimulacoes.metricas.dominio;

/**
 * Os indicadores que o sistema calcula sozinho (RN-28), somados sobre as sessões que entram nas métricas e têm os
 * contadores do encerramento.
 *
 * @param sessoes as sessões somadas
 * @param perguntasDaTurma a soma das perguntas
 * @param respostasDaIa a soma das respostas do personagem
 * @param duracaoEfetivaSeg a soma do tempo de conversa
 * @param tempoEmPausaSeg a soma das pausas
 */
public record Uso(int sessoes, long perguntasDaTurma, long respostasDaIa, long duracaoEfetivaSeg, long tempoEmPausaSeg) {

    public Uso {
        if (sessoes < 0 || perguntasDaTurma < 0 || respostasDaIa < 0 || duracaoEfetivaSeg < 0 || tempoEmPausaSeg < 0) {
            throw new IllegalArgumentException("Os indicadores de uso não podem ser negativos");
        }
    }

    public static Uso vazio() {
        return new Uso(0, 0, 0, 0, 0);
    }

    public Razao perguntasPorSessao() {
        return new Razao(perguntasDaTurma, sessoes);
    }

    public Razao respostasPorSessao() {
        return new Razao(respostasDaIa, sessoes);
    }

    /** A duração efetiva média, em segundos. */
    public Razao duracaoMediaSeg() {
        return new Razao(duracaoEfetivaSeg, sessoes);
    }

    /** O tempo em pausa médio, em segundos. */
    public Razao tempoMedioEmPausaSeg() {
        return new Razao(tempoEmPausaSeg, sessoes);
    }
}
