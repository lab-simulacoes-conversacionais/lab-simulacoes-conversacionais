package br.ufg.inf.labsimulacoes.sessoes.dominio;

import java.util.List;
import java.util.Objects;

/**
 * Quantos estudantes escolheram cada alternativa de uma questão do quiz (RF-28). Só a contagem: a turma
 * responde sem se identificar, com mãos levantadas, cartões ou papel (RN-27).
 *
 * @param questao posição da questão no quiz da versão, a partir de 1
 * @param porAlternativa a contagem de cada uma das quatro alternativas, na ordem em que foram projetadas
 */
public record RespostasDaQuestao(int questao, List<Integer> porAlternativa) {

    /** RN-26: toda questão do quiz tem quatro alternativas. */
    public static final int NUMERO_DE_ALTERNATIVAS = 4;

    public RespostasDaQuestao {
        if (questao < 1) {
            throw new IllegalArgumentException("A questão do quiz é numerada a partir de 1, e veio " + questao);
        }
        if (porAlternativa == null || porAlternativa.size() != NUMERO_DE_ALTERNATIVAS) {
            throw new IllegalArgumentException("Informe a contagem das " + NUMERO_DE_ALTERNATIVAS
                    + " alternativas da questão " + questao);
        }
        if (porAlternativa.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException("Falta a contagem de uma alternativa da questão " + questao
                    + "; use 0 se ninguém a escolheu");
        }
        if (porAlternativa.stream().anyMatch(contagem -> contagem < 0)) {
            throw new IllegalArgumentException("A contagem da questão " + questao + " não pode ser negativa");
        }
        porAlternativa = List.copyOf(porAlternativa);
    }

    /**
     * Quantos responderam a questão: quem não respondeu não entra em nenhuma alternativa. Em {@code long},
     * para uma contagem enorme não dar a volta no {@code int} e passar pelo RN-27.
     */
    public long total() {
        return porAlternativa.stream().mapToLong(Integer::longValue).sum();
    }
}
