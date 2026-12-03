package br.ufg.inf.labsimulacoes.eventos;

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

/** O retrato da sessão cujos contadores mudaram depois do encerramento (RF-29, RF-31). */
class RegistroDaSessaoAtualizadoTest {

    private static final Instant INICIO = Instant.parse("2026-11-30T13:00:00Z");
    private static final Instant FIM = INICIO.plusSeconds(1800);
    private static final Instant DEPOIS = FIM.plusSeconds(20);

    /**
     * RNF-01, RN-11 e RN-31: só ids, números, datas e o tipo da sessão, sem nenhum texto e sem o professor. Um campo
     * novo de outro tipo, ou com outro nome, faz este teste falhar e pede uma decisão.
     */
    @Test
    void soLevaIdsNumerosDatasEOTipoSemOProfessor() {
        Set<Class<?>> permitidos =
                Set.of(long.class, int.class, Integer.class, Instant.class, SessaoEncerrada.Tipo.class);

        assertThat(RegistroDaSessaoAtualizado.class.isRecord()).isTrue();
        assertThat(Arrays.stream(RegistroDaSessaoAtualizado.class.getRecordComponents()).map(RecordComponent::getType))
                .allMatch(permitidos::contains, "id, número, data ou o tipo")
                .noneMatch(CharSequence.class::isAssignableFrom)
                .noneMatch(tipo -> tipo == char.class || tipo == Character.class);
        assertThat(Arrays.stream(RegistroDaSessaoAtualizado.class.getRecordComponents()).map(RecordComponent::getName))
                .containsExactly(
                        "sessaoId", "versaoId", "turmaId", "tipo", "engajamento", "perguntasDaTurma", "respostasDaIa",
                        "duracaoEfetivaSeg", "tempoEmPausaSeg", "iniciadaEm", "encerradaEm", "atualizadoEm")
                .noneMatch(nome -> nome.toLowerCase().contains("professor"));
    }

    @Test
    void engajamentoNuloEhAceito() {
        assertThat(evento(null, DEPOIS).engajamento()).isNull();
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 6, -1})
    void engajamentoForaDeUmACincoEhRecusado(int engajamento) {
        assertThatThrownBy(() -> evento(engajamento, DEPOIS))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("de 1 a 5");
    }

    @Test
    void contadoresNegativosSaoRecusados() {
        assertThatThrownBy(() -> evento(-1, 0, 0, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> evento(0, -1, 0, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> evento(0, 0, -1, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> evento(0, 0, 0, -1)).isInstanceOf(IllegalArgumentException.class);
    }

    /** O retrato novo vale mais que o do encerramento só se vier depois dele. */
    @Test
    void atualizacaoVemDepoisDoEncerramento() {
        assertThatCode(() -> evento(3, FIM.plusNanos(1000))).doesNotThrowAnyException();
        assertThatThrownBy(() -> evento(3, FIM))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("depois do encerramento");
        assertThatThrownBy(() -> evento(3, FIM.minusSeconds(1))).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void tipoEDatasSaoObrigatorios() {
        assertThatThrownBy(() -> new RegistroDaSessaoAtualizado(1, 2, 3, null, 3, 0, 0, 0, 0, INICIO, FIM, DEPOIS))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new RegistroDaSessaoAtualizado(
                        1, 2, 3, SessaoEncerrada.Tipo.SIMULACAO, 3, 0, 0, 0, 0, null, FIM, DEPOIS))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new RegistroDaSessaoAtualizado(
                        1, 2, 3, SessaoEncerrada.Tipo.SIMULACAO, 3, 0, 0, 0, 0, INICIO, null, DEPOIS))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new RegistroDaSessaoAtualizado(
                        1, 2, 3, SessaoEncerrada.Tipo.SIMULACAO, 3, 0, 0, 0, 0, INICIO, FIM, null))
                .isInstanceOf(NullPointerException.class);
    }

    private static RegistroDaSessaoAtualizado evento(Integer engajamento, Instant atualizadoEm) {
        return new RegistroDaSessaoAtualizado(
                1, 2, 3, SessaoEncerrada.Tipo.SIMULACAO, engajamento, 5, 4, 1500, 300, INICIO, FIM, atualizadoEm);
    }

    private static RegistroDaSessaoAtualizado evento(int perguntas, int respostas, int duracao, int pausa) {
        return new RegistroDaSessaoAtualizado(
                1, 2, 3, SessaoEncerrada.Tipo.SIMULACAO, 3, perguntas, respostas, duracao, pausa, INICIO, FIM, DEPOIS);
    }
}
