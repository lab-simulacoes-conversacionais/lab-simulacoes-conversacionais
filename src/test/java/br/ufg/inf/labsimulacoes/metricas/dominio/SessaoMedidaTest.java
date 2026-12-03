package br.ufg.inf.labsimulacoes.metricas.dominio;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

/** RN-28: só a nota da participação decide se a sessão entra nas métricas. */
class SessaoMedidaTest {

    private static final ContadoresDaSessao CONTADORES = new ContadoresDaSessao(12, 10, 1500, 300);
    private static final QuizDaSessao QUIZ = new QuizDaSessao(20, 3, 60, 45);

    @ParameterizedTest
    @ValueSource(ints = {1, 2, 3, 4, 5})
    void comANotaEntraNasMetricas(int nota) {
        assertThat(sessao(TipoDaSessao.SIMULACAO, nota, null, null).entraNasMetricas()).isTrue();
    }

    /** Nem os contadores nem o quiz põem a sessão sem nota nas métricas, em nenhum dos tipos. */
    @ParameterizedTest
    @EnumSource(TipoDaSessao.class)
    void semANotaNaoEntraNasMetricas(TipoDaSessao tipo) {
        assertThat(sessao(tipo, null, CONTADORES, QUIZ).entraNasMetricas()).isFalse();
        assertThat(sessao(tipo, null, null, null).entraNasMetricas()).isFalse();
    }

    /** A sessão encerrada antes do RF-29, sem contadores, entra se tiver a nota: os contadores só faltam no uso. */
    @Test
    void semContadoresEntraSeTiverANota() {
        assertThat(sessao(TipoDaSessao.CONTROLE, 3, null, null).entraNasMetricas()).isTrue();
    }

    private static SessaoMedida sessao(
            TipoDaSessao tipo, Integer engajamento, ContadoresDaSessao contadores, QuizDaSessao quiz) {
        return new SessaoMedida(1, 2, 3, 4, tipo, engajamento, contadores, quiz, Instant.parse("2001-06-12T15:00:00Z"));
    }
}
