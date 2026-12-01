package br.ufg.inf.labsimulacoes.ia;

/**
 * Quiz sugerido pela IA.
 *
 * @param metadadosId linha de resposta_ia_meta com o rastro da geração (RNF-10)
 */
public record SugestaoDeQuiz(QuizSugerido quiz, long metadadosId) {

    public SugestaoDeQuiz {
        if (quiz == null) {
            throw new IllegalArgumentException("O quiz sugerido é obrigatório");
        }
    }
}
