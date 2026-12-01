package br.ufg.inf.labsimulacoes.sessoes.dominio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

/** RNF-15: o registro de cada execução da retenção. */
class ExecucaoDaRetencaoTest {

    private static final Instant AGORA = Instant.parse("2027-10-01T06:00:00Z");
    private static final LocalDate FIM_DA_POC = LocalDate.of(2027, 6, 30);

    /** Depois do prazo, a execução é registrada mesmo sem nada a apagar. */
    @Test
    void aceitaExecucaoSemNadaAApagar() {
        assertThat(new ExecucaoDaRetencao(AGORA, FIM_DA_POC, 0, 0, 0, 0).mensagensApagadas()).isZero();
    }

    /** A sessão que falhou fica como estava; as outras são apagadas, e a falha fica registrada. */
    @Test
    void registraAsSessoesComFalha() {
        assertThat(new ExecucaoDaRetencao(AGORA, FIM_DA_POC, 0, 0, 12, 1).sessoesComFalha()).isOne();
    }

    @Test
    void registraAsSessoesEsquecidasEncerradas() {
        assertThat(new ExecucaoDaRetencao(AGORA, FIM_DA_POC, 2, 0, 5, 0).sessoesEncerradas()).isEqualTo(2);
    }

    @Test
    void recusaQuantidadesNegativas() {
        assertThatThrownBy(() -> new ExecucaoDaRetencao(AGORA, FIM_DA_POC, 0, -1, 0, 0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("As quantidades da execução da retenção não podem ser negativas");
        assertThatThrownBy(() -> new ExecucaoDaRetencao(AGORA, FIM_DA_POC, 0, 0, -1, 0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ExecucaoDaRetencao(AGORA, FIM_DA_POC, 0, 0, 0, -1))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ExecucaoDaRetencao(AGORA, FIM_DA_POC, -1, 0, 0, 0))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void exigeOMomentoEOFimDaPoc() {
        assertThatThrownBy(() -> new ExecucaoDaRetencao(null, FIM_DA_POC, 0, 0, 0, 0)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new ExecucaoDaRetencao(AGORA, null, 0, 0, 0, 0)).isInstanceOf(NullPointerException.class);
    }
}
