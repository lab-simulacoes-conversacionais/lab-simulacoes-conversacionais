package br.ufg.inf.labsimulacoes.ia;

import java.util.List;
import java.util.Objects;

/**
 * Quiz sugerido pela IA para um cenário (RF-27), no formato estruturado que o modelo devolve. As
 * questões chegam como vieram; quem chama confere o formato do RN-26.
 *
 * @param questoes na ordem em que a IA escreveu
 */
public record QuizSugerido(List<QuestaoSugerida> questoes) {

    public QuizSugerido {
        questoes = questoes == null ? List.of() : questoes.stream().filter(Objects::nonNull).toList();
    }
}
