package br.ufg.inf.labsimulacoes.sessoes.dominio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

/** RN-28: a participação da turma no encerramento é escolhida de propósito, com ou sem nota. */
class ParticipacaoDaTurmaTest {

    @Test
    void registradaTemANota() {
        ParticipacaoDaTurma participacao = ParticipacaoDaTurma.registrada(new NotaDeEngajamento(3));

        assertThat(participacao.nota()).contains(new NotaDeEngajamento(3));
        assertThat(participacao).isEqualTo(ParticipacaoDaTurma.registrada(new NotaDeEngajamento(3)))
                .hasSameHashCodeAs(ParticipacaoDaTurma.registrada(new NotaDeEngajamento(3)))
                .isNotEqualTo(ParticipacaoDaTurma.registrada(new NotaDeEngajamento(4)))
                .hasToString("ParticipacaoDaTurma[3]");
    }

    @Test
    void naoRegistradaNaoTemNota() {
        ParticipacaoDaTurma participacao = ParticipacaoDaTurma.naoRegistrada();

        assertThat(participacao.nota()).isEmpty();
        assertThat(participacao).isEqualTo(ParticipacaoDaTurma.naoRegistrada())
                .isNotEqualTo(ParticipacaoDaTurma.registrada(new NotaDeEngajamento(1)))
                .hasToString("ParticipacaoDaTurma[não registrada]");
    }

    /** Uma nota ausente por esquecimento não vira "sem nota": quem não registra escolhe naoRegistrada(). */
    @Test
    void registradaSemNotaERecusada() {
        assertThatThrownBy(() -> ParticipacaoDaTurma.registrada(null)).isInstanceOf(NullPointerException.class);
    }
}
