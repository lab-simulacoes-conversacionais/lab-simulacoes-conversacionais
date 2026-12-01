package br.ufg.inf.labsimulacoes.cenarios.dominio;

import java.util.List;
import java.util.Optional;

/**
 * Uma questão do quiz como a IA sugeriu (RF-27), ainda sem garantia do formato do RN-26: o quiz só
 * aproveita as que estiverem completas ({@link QuizDoCenario#sugeridoPelaIa}).
 *
 * @param alternativas na ordem em que a IA escreveu
 * @param correta posição da alternativa correta, a partir de 0; {@code null} se a IA não informou
 */
public record QuestaoSugeridaPelaIa(String enunciado, String habilidade, List<String> alternativas, Integer correta) {

    public QuestaoSugeridaPelaIa {
        alternativas = alternativas == null ? List.of() : alternativas;
    }

    /** A questão do quiz, se ela já veio completa (RN-26); vazio no lugar do erro de cada regra. */
    Optional<QuestaoDoQuiz> noFormatoDoQuiz() {
        if (correta == null) {
            return Optional.empty();
        }
        try {
            return Optional.of(new QuestaoDoQuiz(enunciado, habilidade, alternativas, correta));
        } catch (IllegalArgumentException | NullPointerException foraDoFormato) {
            return Optional.empty();
        }
    }
}
