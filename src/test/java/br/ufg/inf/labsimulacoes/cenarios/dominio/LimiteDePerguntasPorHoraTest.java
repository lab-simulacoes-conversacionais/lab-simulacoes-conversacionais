package br.ufg.inf.labsimulacoes.cenarios.dominio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import br.ufg.inf.labsimulacoes.cenarios.CotaDePerguntasEsgotada;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** RN-38: limite de perguntas ao personagem por usuário e janela, sem Redis nem Spring. */
class LimiteDePerguntasPorHoraTest {

    private static final Duration UMA_HORA = Duration.ofHours(1);
    private static final LimiteDePerguntasPorHora TRINTA_POR_HORA = new LimiteDePerguntasPorHora(30, UMA_HORA);

    @ParameterizedTest
    @ValueSource(longs = {0, 1, 29, 30})
    void perguntasAteOLimitePassam(long perguntas) {
        assertThatCode(() -> TRINTA_POR_HORA.exigirDentro(new ContagemNaJanela(perguntas, UMA_HORA)))
                .doesNotThrowAnyException();
    }

    @Test
    void trigesimaPrimeiraPerguntaERecusadaComOTempoQueFalta() {
        assertThatThrownBy(() -> TRINTA_POR_HORA.exigirDentro(new ContagemNaJanela(31, Duration.ofMinutes(12))))
                .isInstanceOfSatisfying(CotaDePerguntasEsgotada.class,
                        erro -> assertThat(erro.espera()).isEqualTo(Duration.ofMinutes(12)))
                .hasMessageContaining("30 perguntas ao personagem em 60 minutos")
                .hasMessageContaining("somando o teste dos cenários e as sessões em sala")
                .hasMessageContaining("Tente de novo em 12 minutos");
    }

    /** O aviso nunca promete menos tempo que o real: segundos quebrados viram mais um minuto. */
    @Test
    void esperaQuebradaArredondaParaCima() {
        assertThatThrownBy(() -> TRINTA_POR_HORA.exigirDentro(new ContagemNaJanela(31, Duration.ofSeconds(61))))
                .hasMessageContaining("Tente de novo em 2 minutos");
        assertThatThrownBy(() -> TRINTA_POR_HORA.exigirDentro(new ContagemNaJanela(31, Duration.ZERO)))
                .hasMessageEndingWith("Tente de novo em 1 minuto.");
    }

    @Test
    void limitePrecisaAceitarAoMenosUmaPergunta() {
        assertThatThrownBy(() -> new LimiteDePerguntasPorHora(0, UMA_HORA)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void janelaPrecisaSerPositiva() {
        assertThatThrownBy(() -> new LimiteDePerguntasPorHora(30, Duration.ZERO))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new LimiteDePerguntasPorHora(30, Duration.ofMinutes(-1)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new LimiteDePerguntasPorHora(30, null)).isInstanceOf(NullPointerException.class);
    }

    @Test
    void contagemNaoAceitaValoresNegativos() {
        assertThatThrownBy(() -> new ContagemNaJanela(-1, UMA_HORA)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ContagemNaJanela(1, Duration.ofSeconds(-1)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ContagemNaJanela(1, null)).isInstanceOf(NullPointerException.class);
    }
}
