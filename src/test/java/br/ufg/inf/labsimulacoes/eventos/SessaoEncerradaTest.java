package br.ufg.inf.labsimulacoes.eventos;

import static br.ufg.inf.labsimulacoes.eventos.SessaoEncerrada.Tipo.SIMULACAO;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.RecordComponent;
import java.time.Instant;
import java.util.Arrays;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** O evento do encerramento (RF-29): só ids, números e datas, e os valores que o RN-28 admite. */
class SessaoEncerradaTest {

    private static final Instant INICIO = Instant.parse("2026-11-30T13:00:00Z");
    private static final Instant FIM = INICIO.plusSeconds(1800);

    /**
     * RNF-01, RN-11: nenhum texto sai de Sessões por este evento. Cada campo é um id, um número, uma data ou o
     * tipo da sessão, um enum de valores fixos (RF-30); um campo novo de outro tipo, como String, outro enum ou
     * lista, faz este teste falhar e pede uma decisão.
     */
    @Test
    void soLevaIdsNumerosDatasEOTipo() {
        Set<Class<?>> permitidos =
                Set.of(long.class, int.class, Integer.class, Instant.class, SessaoEncerrada.Tipo.class);

        assertThat(SessaoEncerrada.class.isRecord()).isTrue();
        assertThat(Arrays.stream(SessaoEncerrada.class.getRecordComponents()).map(RecordComponent::getType))
                .allMatch(permitidos::contains, "id, número, data ou o tipo")
                .noneMatch(CharSequence.class::isAssignableFrom)
                .noneMatch(tipo -> tipo == char.class || tipo == Character.class);
        assertThat(Arrays.stream(SessaoEncerrada.class.getRecordComponents()).map(RecordComponent::getName))
                .containsExactly(
                        "sessaoId", "versaoId", "turmaId", "professorId", "tipo", "engajamento", "perguntasDaTurma",
                        "respostasDaIa", "duracaoEfetivaSeg", "tempoEmPausaSeg", "iniciadaEm", "encerradaEm");
    }

    /** RN-28: a nota é opcional; quem escuta deixa a sessão sem nota fora das métricas. */
    @Test
    void engajamentoNuloEhAceito() {
        assertThat(evento(null).engajamento()).isNull();
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 3, 5})
    void engajamentoDeUmACincoEhAceito(int engajamento) {
        assertThatCode(() -> evento(engajamento)).doesNotThrowAnyException();
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 6, -1})
    void engajamentoForaDeUmACincoEhRecusado(int engajamento) {
        assertThatThrownBy(() -> evento(engajamento))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("de 1 a 5");
    }

    @Test
    void contadoresNegativosSaoRecusados() {
        assertThatThrownBy(() -> new SessaoEncerrada(1, 2, 3, 4, SIMULACAO, 3, -1, 0, 0, 0, INICIO, FIM))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new SessaoEncerrada(1, 2, 3, 4, SIMULACAO, 3, 0, -1, 0, 0, INICIO, FIM))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new SessaoEncerrada(1, 2, 3, 4, SIMULACAO, 3, 0, 0, -1, 0, INICIO, FIM))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new SessaoEncerrada(1, 2, 3, 4, SIMULACAO, 3, 0, 0, 0, -1, INICIO, FIM))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void tipoEhObrigatorio() {
        assertThatThrownBy(() -> new SessaoEncerrada(1, 2, 3, 4, null, 3, 0, 0, 0, 0, INICIO, FIM))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void inicioEEncerramentoSaoObrigatorios() {
        assertThatThrownBy(() -> new SessaoEncerrada(1, 2, 3, 4, SIMULACAO, 3, 0, 0, 0, 0, null, FIM))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new SessaoEncerrada(1, 2, 3, 4, SIMULACAO, 3, 0, 0, 0, 0, INICIO, null))
                .isInstanceOf(NullPointerException.class);
    }

    private static SessaoEncerrada evento(Integer engajamento) {
        return new SessaoEncerrada(1, 2, 3, 4, SIMULACAO, engajamento, 5, 4, 1500, 300, INICIO, FIM);
    }
}
