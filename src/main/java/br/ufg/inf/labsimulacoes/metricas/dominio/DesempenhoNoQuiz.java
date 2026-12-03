package br.ufg.inf.labsimulacoes.metricas.dominio;

/**
 * O desempenho no quiz (RF-28, RF-31): os acertos sobre as respostas das questões aplicadas. Quem estava presente
 * e não respondeu não conta como erro; os presentes ficam à parte.
 *
 * @param sessoes as sessões com o quiz registrado
 * @param presentes a soma dos presentes
 * @param respostas a soma das respostas das questões aplicadas
 * @param acertos a soma das respostas na alternativa correta
 */
public record DesempenhoNoQuiz(int sessoes, long presentes, long respostas, long acertos) {

    public DesempenhoNoQuiz {
        if (sessoes < 0 || presentes < 0 || respostas < 0 || acertos < 0 || acertos > respostas) {
            throw new IllegalArgumentException("Os acertos vão de zero às respostas, sem valor negativo");
        }
    }

    public static DesempenhoNoQuiz vazio() {
        return new DesempenhoNoQuiz(0, 0, 0, 0);
    }

    /** Σ acertos ÷ Σ respostas; vazia sem nenhuma resposta. */
    public Razao taxaDeAcerto() {
        return new Razao(acertos, respostas);
    }
}
