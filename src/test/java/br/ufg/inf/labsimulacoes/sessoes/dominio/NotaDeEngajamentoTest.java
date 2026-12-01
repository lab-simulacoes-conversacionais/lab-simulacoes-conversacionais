package br.ufg.inf.labsimulacoes.sessoes.dominio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** RN-28: a participação da turma, de 1 a 5. */
class NotaDeEngajamentoTest {

    @ParameterizedTest
    @ValueSource(ints = {1, 2, 3, 4, 5})
    void aceitaDeUmACinco(int valor) {
        assertThat(new NotaDeEngajamento(valor).valor()).isEqualTo(valor);
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 6, -1, Integer.MIN_VALUE, Integer.MAX_VALUE})
    void recusaForaDeUmACincoComMensagemEmPortugues(int valor) {
        assertThatThrownBy(() -> new NotaDeEngajamento(valor))
                .isInstanceOf(NotaDeEngajamentoInvalida.class)
                .hasMessage("A participação da turma vai de 1 (quase ninguém) a 5 (praticamente todos), e veio "
                        + valor + " (RN-28)");
    }

    /** As opções da tela do encerramento: a escala inteira, em ordem. */
    @Test
    void todasVaoDeUmACincoEmOrdem() {
        assertThat(NotaDeEngajamento.todas()).extracting(NotaDeEngajamento::valor).containsExactly(1, 2, 3, 4, 5);
    }

    /** Os três pontos que o RN-28 nomeia; o 2 e o 4 ficam entre eles. */
    @Test
    void rotulosDoRn28() {
        assertThat(new NotaDeEngajamento(1).rotulo()).contains("Quase ninguém");
        assertThat(new NotaDeEngajamento(2).rotulo()).isEmpty();
        assertThat(new NotaDeEngajamento(3).rotulo()).contains("Cerca de metade");
        assertThat(new NotaDeEngajamento(4).rotulo()).isEmpty();
        assertThat(new NotaDeEngajamento(5).rotulo()).contains("Praticamente todos");
    }
}
