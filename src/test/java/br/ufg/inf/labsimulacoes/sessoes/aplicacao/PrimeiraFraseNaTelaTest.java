package br.ufg.inf.labsimulacoes.sessoes.aplicacao;

import static org.assertj.core.api.Assertions.assertThat;

import br.ufg.inf.labsimulacoes.eventos.SessaoEncerrada;
import io.micrometer.core.instrument.MockClock;
import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.distribution.CountAtBucket;
import io.micrometer.core.instrument.simple.SimpleConfig;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

/** RNF-03, issue #120: o tempo até a primeira frase, com o relógio do registro de métricas sob controle. */
class PrimeiraFraseNaTelaTest {

    private static final long SESSAO = 7;

    private final MockClock relogio = new MockClock();
    private final SimpleMeterRegistry metricas = new SimpleMeterRegistry(SimpleConfig.DEFAULT, relogio);
    private final PrimeiraFraseNaTela primeiraFrase = new PrimeiraFraseNaTela(metricas);

    @Test
    void medeDoEnvioDaPerguntaAtePrimeiraFrase() {
        var inicio = primeiraFrase.comecar();
        relogio.add(Duration.ofMillis(300));
        primeiraFrase.perguntaAceita(SESSAO, inicio);
        relogio.add(Duration.ofMillis(2200));

        primeiraFrase.fraseEnviada(SESSAO);
        primeiraFrase.fraseEnviada(SESSAO);

        assertThat(timer().count()).as("só a primeira frase conta").isEqualTo(1);
        assertThat(timer().totalTime(TimeUnit.MILLISECONDS)).isEqualTo(2500);
        assertThat(primeiraFrase.emCurso()).isZero();
    }

    /** O histograma tem o limite de 3 s do RNF-03, para a consulta "fração dentro de 3 s". */
    @Test
    void histogramaTemOLimiteDoRnf03ESemTags() {
        assertThat(Arrays.stream(timer().takeSnapshot().histogramCounts()).map(CountAtBucket::bucket))
                .contains(TimeUnit.MILLISECONDS.toNanos(500) * 1.0, TimeUnit.SECONDS.toNanos(3) * 1.0,
                        TimeUnit.SECONDS.toNanos(10) * 1.0);
        assertThat(timer().getId().getTags()).isEmpty();
    }

    @Test
    void perguntaRecusadaNaoMede() {
        primeiraFrase.comecar();

        primeiraFrase.fraseEnviada(SESSAO);

        assertThat(timer().count()).isZero();
    }

    /** Bloqueio, falha, dado pessoal e tela fechada descartam, e o "tentar de novo" depois não mede nada. */
    @Test
    void saidaSemFraseDescartaETentarDeNovoNaoMede() {
        primeiraFrase.perguntaAceita(SESSAO, primeiraFrase.comecar());

        primeiraFrase.descartar(SESSAO);
        relogio.add(Duration.ofMinutes(2));
        primeiraFrase.fraseEnviada(SESSAO);

        assertThat(timer().count()).isZero();
        assertThat(primeiraFrase.medindo(SESSAO)).isFalse();
    }

    /** Uma pergunta nova na mesma sessão substitui a anterior, que ficou sem frase. */
    @Test
    void novaPerguntaNaMesmaSessaoSubstituiAAnterior() {
        primeiraFrase.perguntaAceita(SESSAO, primeiraFrase.comecar());
        relogio.add(Duration.ofSeconds(30));
        primeiraFrase.perguntaAceita(SESSAO, primeiraFrase.comecar());
        relogio.add(Duration.ofSeconds(1));

        primeiraFrase.fraseEnviada(SESSAO);

        assertThat(timer().count()).isEqualTo(1);
        assertThat(timer().totalTime(TimeUnit.SECONDS)).isEqualTo(1);
        assertThat(primeiraFrase.emCurso()).isZero();
    }

    @Test
    void encerramentoDescarta() {
        primeiraFrase.perguntaAceita(SESSAO, primeiraFrase.comecar());

        primeiraFrase.aoEncerrar(new SessaoEncerrada(SESSAO, 3, 2, 1, SessaoEncerrada.Tipo.SIMULACAO, null, 1, 0, 60, 0,
                Instant.parse("2026-11-30T14:00:00Z"), Instant.parse("2026-11-30T14:01:00Z")));

        assertThat(primeiraFrase.medindo(SESSAO)).isFalse();
    }

    /** A medição mais velha que a validade sai na pergunta seguinte de qualquer sessão. */
    @Test
    void medicaoVelhaExpira() {
        primeiraFrase.perguntaAceita(1, primeiraFrase.comecar());
        relogio.add(PrimeiraFraseNaTela.VALIDADE.plusSeconds(1));

        primeiraFrase.perguntaAceita(2, primeiraFrase.comecar());

        assertThat(primeiraFrase.medindo(1)).isFalse();
        assertThat(primeiraFrase.medindo(2)).isTrue();
    }

    /** No limite de sessões, a pergunta nova não é medida, e o mapa não cresce. */
    @Test
    void mapaTemLimite() {
        for (long sessao = 1; sessao <= PrimeiraFraseNaTela.LIMITE_DE_SESSOES; sessao++) {
            primeiraFrase.perguntaAceita(sessao, primeiraFrase.comecar());
        }

        primeiraFrase.perguntaAceita(PrimeiraFraseNaTela.LIMITE_DE_SESSOES + 1L, primeiraFrase.comecar());

        assertThat(primeiraFrase.emCurso()).isEqualTo(PrimeiraFraseNaTela.LIMITE_DE_SESSOES);
        assertThat(primeiraFrase.medindo(PrimeiraFraseNaTela.LIMITE_DE_SESSOES + 1L)).isFalse();
    }

    private Timer timer() {
        return metricas.get(PrimeiraFraseNaTela.METRICA).timer();
    }
}
