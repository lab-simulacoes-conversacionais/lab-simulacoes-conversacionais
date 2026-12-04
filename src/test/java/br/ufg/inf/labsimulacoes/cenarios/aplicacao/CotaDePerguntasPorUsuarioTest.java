package br.ufg.inf.labsimulacoes.cenarios.aplicacao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import br.ufg.inf.labsimulacoes.InfraestruturaDeTeste;
import br.ufg.inf.labsimulacoes.cenarios.CotaDePerguntas;
import br.ufg.inf.labsimulacoes.cenarios.CotaDePerguntasEsgotada;
import br.ufg.inf.labsimulacoes.cenarios.dominio.LimiteDePerguntasPorHora;
import java.time.Duration;
import java.util.concurrent.ThreadLocalRandom;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

/**
 * RN-38 pela API pública, com o Redis real e o limite da configuração. Cada teste usa um id de usuário
 * novo, e a chave vence sozinha no fim da janela.
 */
@SpringBootTest
@Import(InfraestruturaDeTeste.class)
class CotaDePerguntasPorUsuarioTest {

    @Autowired
    private CotaDePerguntas cota;

    @Autowired
    private LimiteDePerguntasPorHora limite;

    private long usuarioId;

    @BeforeEach
    void escolherUsuario() {
        usuarioId = ThreadLocalRandom.current().nextLong(1_000_000_000L, Long.MAX_VALUE);
    }

    @Test
    void perguntasAteOLimitePassamEAProximaERecusada() {
        for (int i = 0; i < limite.perguntasPorJanela(); i++) {
            cota.consumir(usuarioId);
        }

        assertThatThrownBy(() -> cota.consumir(usuarioId))
                .isInstanceOfSatisfying(CotaDePerguntasEsgotada.class, erro -> assertThat(erro.espera())
                        .isPositive()
                        .isLessThanOrEqualTo(limite.janela()));
    }

    @Test
    void cotaDeUmUsuarioNaoAfetaOutro() {
        for (int i = 0; i < limite.perguntasPorJanela(); i++) {
            cota.consumir(usuarioId);
        }

        assertThatCode(() -> cota.consumir(usuarioId - 1)).doesNotThrowAnyException();
    }

    @Test
    void limiteVemDaConfiguracao() {
        assertThat(limite.janela()).isEqualTo(Duration.ofHours(1));
        assertThat(limite.perguntasPorJanela()).as("o valor dos testes, acima do teto de 40 por versão").isEqualTo(100);
    }
}
