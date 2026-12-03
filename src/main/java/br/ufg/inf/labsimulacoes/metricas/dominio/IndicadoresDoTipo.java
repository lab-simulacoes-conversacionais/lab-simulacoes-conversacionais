package br.ufg.inf.labsimulacoes.metricas.dominio;

import java.util.Objects;

/**
 * Os indicadores das sessões de um tipo só. Simulação e aula expositiva nunca são somadas juntas: a comparação entre
 * elas tem regra própria (RN-30, {@link ComparacaoComAulaExpositiva}).
 */
public record IndicadoresDoTipo(TipoDaSessao tipo, Engajamento engajamento, Uso uso, DesempenhoNoQuiz quiz) {

    public IndicadoresDoTipo {
        Objects.requireNonNull(tipo, "tipo");
        Objects.requireNonNull(engajamento, "engajamento");
        Objects.requireNonNull(uso, "uso");
        Objects.requireNonNull(quiz, "quiz");
    }
}
