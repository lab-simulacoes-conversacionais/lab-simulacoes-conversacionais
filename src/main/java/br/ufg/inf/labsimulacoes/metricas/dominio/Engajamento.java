package br.ufg.inf.labsimulacoes.metricas.dominio;

import java.util.List;

/**
 * RN-28: a participação registrada pelo professor nas sessões que entram nas métricas.
 *
 * @param sessoes as sessões com a nota
 * @param distribuicao quantas sessões tiveram cada nota, da 1 à 5, nesta ordem
 */
public record Engajamento(int sessoes, List<Integer> distribuicao) {

    public Engajamento {
        distribuicao = List.copyOf(distribuicao);
        if (distribuicao.size() != 5 || distribuicao.stream().anyMatch(quantidade -> quantidade < 0)) {
            throw new IllegalArgumentException("A distribuição tem as cinco notas, sem quantidade negativa");
        }
        if (distribuicao.stream().mapToInt(Integer::intValue).sum() != sessoes) {
            throw new IllegalArgumentException("A distribuição soma as sessões com nota");
        }
    }

    public static Engajamento vazio() {
        return new Engajamento(0, List.of(0, 0, 0, 0, 0));
    }

    /** A nota média, de 1 a 5; vazia sem nenhuma sessão com nota. */
    public Razao media() {
        long soma = 0;
        for (int nota = 1; nota <= 5; nota++) {
            soma += (long) nota * distribuicao.get(nota - 1);
        }
        return new Razao(soma, sessoes);
    }
}
