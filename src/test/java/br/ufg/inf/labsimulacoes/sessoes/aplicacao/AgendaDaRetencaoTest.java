package br.ufg.inf.labsimulacoes.sessoes.aplicacao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.config.ScheduledTaskHolder;

/** A retenção agendada (RN-33, RNF-15) só existe quando a propriedade dela a liga. */
class AgendaDaRetencaoTest {

    private static final Instant AGORA = Instant.parse("2027-10-01T06:00:00Z");

    private final RetencaoDasConversas retencao = mock(RetencaoDasConversas.class);
    private final Relogio relogio = mock(Relogio.class);

    private final ApplicationContextRunner contexto = new ApplicationContextRunner()
            .withBean(RetencaoDasConversas.class, () -> retencao)
            .withBean(Relogio.class, () -> relogio)
            .withUserConfiguration(AgendaDaRetencao.class);

    @Test
    void ligadaPelaPropriedade() {
        contexto.withPropertyValues("sessoes.retencao.executar-automaticamente=true")
                .run(aplicacao -> assertThat(aplicacao).hasSingleBean(AgendaDaRetencao.class));
    }

    @Test
    void desligadaSemAPropriedadeOuComFalse() {
        contexto.run(aplicacao -> assertThat(aplicacao).doesNotHaveBean(AgendaDaRetencao.class));
        contexto.withPropertyValues("sessoes.retencao.executar-automaticamente=false")
                .run(aplicacao -> assertThat(aplicacao).doesNotHaveBean(AgendaDaRetencao.class));
    }

    /** A agenda e o fuso do application.properties são válidos, e a execução fica agendada. */
    @Test
    void agendaDaConfiguracaoEhValida() {
        contexto.withInitializer(new ConfigDataApplicationContextInitializer())
                .withUserConfiguration(ComAgendamento.class)
                .withPropertyValues("sessoes.retencao.executar-automaticamente=true")
                .run(aplicacao -> {
                    assertThat(aplicacao).hasNotFailed();
                    assertThat(aplicacao.getBean(ScheduledTaskHolder.class).getScheduledTasks()).hasSize(1);
                });
    }

    @Test
    void executaComAHoraDoRelogio() {
        when(relogio.agora()).thenReturn(AGORA);

        new AgendaDaRetencao(retencao, relogio).executarAgora();

        verify(retencao).executar(AGORA);
    }

    /** Uma falha fica no log, e a execução do dia seguinte tenta de novo. */
    @Test
    void falhaNaoDerrubaOAgendamento() {
        when(relogio.agora()).thenReturn(AGORA);
        when(retencao.executar(AGORA)).thenThrow(new IllegalStateException("Banco fora do ar"));

        new AgendaDaRetencao(retencao, relogio).executarAgora();

        verify(retencao).executar(AGORA);
    }

    @Configuration(proxyBeanMethods = false)
    @EnableScheduling
    static class ComAgendamento {}
}
