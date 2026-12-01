package br.ufg.inf.labsimulacoes.cenarios.dominio;

import java.util.Collection;
import java.util.List;

/**
 * Quiz aplicado depois da simulação (RF-27, RN-26). Faz parte da versão do cenário: é revisado e
 * aprovado com ela e, como ela, não muda depois de aprovado (RN-08).
 *
 * <p>O rascunho aceita o quiz incompleto, com menos de {@value #MINIMO_DE_QUESTOES} questões ou com
 * questões ligadas a habilidades que saíram do cenário; isso conta como pendência no envio à curadoria.
 * O máximo de {@value #MAXIMO_DE_QUESTOES} vale desde o rascunho, como a duração do cenário (RN-17).
 *
 * @param questoes na ordem em que são projetadas
 */
public record QuizDoCenario(List<QuestaoDoQuiz> questoes) {

    public static final int MINIMO_DE_QUESTOES = 3;
    public static final int MAXIMO_DE_QUESTOES = 10;

    public QuizDoCenario {
        questoes = questoes == null ? List.of() : List.copyOf(questoes);
        if (questoes.size() > MAXIMO_DE_QUESTOES) {
            throw new IllegalArgumentException(
                    "O quiz pode ter no máximo " + MAXIMO_DE_QUESTOES + " questões, e tem " + questoes.size());
        }
    }

    public static QuizDoCenario vazio() {
        return new QuizDoCenario(List.of());
    }

    /** As habilidades avaliadas, sem repetição, na ordem das questões. */
    public List<String> habilidades() {
        return questoes.stream().map(QuestaoDoQuiz::habilidade).distinct().toList();
    }

    boolean temQuestoesSuficientes() {
        return questoes.size() >= MINIMO_DE_QUESTOES;
    }

    /** RN-26: cada questão avalia uma das habilidades da BNCC do cenário. */
    boolean avaliaSo(Collection<String> habilidadesDoCenario) {
        return habilidadesDoCenario.containsAll(habilidades());
    }
}
