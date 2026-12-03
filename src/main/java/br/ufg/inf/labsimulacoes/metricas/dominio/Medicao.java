package br.ufg.inf.labsimulacoes.metricas.dominio;

import java.util.Objects;

/**
 * O que a consulta dos indicadores devolve de um conjunto de sessões (RF-31): os números, ou o aviso de que há
 * sessões de menos para mostrá-los na visão restrita ({@link VisaoDasMetricas}).
 *
 * @param <T> o que é medido: os indicadores de um conjunto, ou uma comparação com a aula expositiva
 */
public sealed interface Medicao<T> permits Medicao.Disponivel, Medicao.Insuficiente {

    /** Os números, quando o conjunto pode ser mostrado. */
    record Disponivel<T>(T valor) implements Medicao<T> {

        public Disponivel {
            Objects.requireNonNull(valor, "valor");
        }
    }

    /**
     * Sessões de menos para mostrar os números. Não traz nenhum número do conjunto, nem quantas sessões ele tem, nem o
     * que ficou de fora: só o mínimo configurado, que não é um dado das aulas.
     *
     * @param minimoDeSessoes quantas sessões o conjunto precisaria ter, ou cada lado, na comparação
     */
    record Insuficiente<T>(int minimoDeSessoes) implements Medicao<T> {

        public Insuficiente {
            if (minimoDeSessoes < 1) {
                throw new IllegalArgumentException("O mínimo de sessões é de 1 em diante, e veio " + minimoDeSessoes);
            }
        }
    }

    /**
     * Os números, para quem sabe que estão disponíveis, como a visão completa do curador.
     *
     * @throws IllegalStateException se a medição for insuficiente
     */
    default T disponivel() {
        if (this instanceof Disponivel<T> disponivel) {
            return disponivel.valor();
        }
        throw new IllegalStateException("A medição não está disponível: há sessões de menos para mostrá-la");
    }
}
