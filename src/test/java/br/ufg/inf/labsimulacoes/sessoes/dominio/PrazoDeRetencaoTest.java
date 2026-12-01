package br.ufg.inf.labsimulacoes.sessoes.dominio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import org.junit.jupiter.api.Test;

/** RN-33: as conversas ficam guardadas até 90 dias após o fim da POC. */
class PrazoDeRetencaoTest {

    private static final ZoneId ESCOLA = ZoneId.of("America/Sao_Paulo");
    private static final PrazoDeRetencao PRAZO = new PrazoDeRetencao(LocalDate.of(2027, 6, 30), ESCOLA);

    @Test
    void ultimoDiaGuardadoEhNoventaDiasDepoisDoFimDaPoc() {
        assertThat(PRAZO.ultimoDiaGuardado()).isEqualTo(LocalDate.of(2027, 9, 28));
    }

    @Test
    void naoVenceDuranteAPocNemNoFimDela() {
        assertThat(PRAZO.vencidoEm(Instant.parse("2027-03-01T12:00:00Z"))).isFalse();
        assertThat(PRAZO.vencidoEm(Instant.parse("2027-06-30T23:00:00Z"))).isFalse();
    }

    /** O último dia guardado vai até a meia-noite seguinte no fuso da escola (UTC−3). */
    @Test
    void ultimoDiaGuardadoAindaNaoEstaVencidoAteAMeiaNoiteDaEscola() {
        assertThat(PRAZO.vencidoEm(Instant.parse("2027-09-28T03:00:00Z"))).isFalse();
        assertThat(PRAZO.vencidoEm(Instant.parse("2027-09-29T02:59:59Z"))).isFalse();
    }

    @Test
    void venceNoDiaSeguinteAoUltimoDiaGuardado() {
        assertThat(PRAZO.vencidoEm(Instant.parse("2027-09-29T03:00:00Z"))).isTrue();
        assertThat(PRAZO.vencidoEm(Instant.parse("2028-01-15T12:00:00Z"))).isTrue();
    }

    /** Já é dia 29 em UTC, mas ainda é dia 28 na escola. */
    @Test
    void oDiaEhODoFusoDaEscolaENaoODoUtc() {
        Instant quaseMeiaNoite = Instant.parse("2027-09-29T01:00:00Z");

        assertThat(PRAZO.vencidoEm(quaseMeiaNoite)).isFalse();
        assertThat(new PrazoDeRetencao(PRAZO.fimDaPoc(), ZoneId.of("UTC")).vencidoEm(quaseMeiaNoite)).isTrue();
    }

    @Test
    void exigeOFimDaPocEOFuso() {
        assertThatThrownBy(() -> new PrazoDeRetencao(null, ESCOLA)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new PrazoDeRetencao(LocalDate.of(2027, 6, 30), null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> PRAZO.vencidoEm(null)).isInstanceOf(NullPointerException.class);
    }
}
