package br.ufg.inf.labsimulacoes.metricas.aplicacao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/** A conferência agendada do custo diário (RNF-13) só existe quando a propriedade dela a liga. */
class AgendaDaVerificacaoTest {

    private final VerificacaoDoCustoDiario verificacao = mock(VerificacaoDoCustoDiario.class);

    private final ApplicationContextRunner contexto = new ApplicationContextRunner()
            .withBean(VerificacaoDoCustoDiario.class, () -> verificacao)
            .withUserConfiguration(AgendaDaVerificacao.class);

    @Test
    void ligadaPelaPropriedade() {
        contexto.withPropertyValues("metricas.custo.verificar-automaticamente=true")
                .run(aplicacao -> assertThat(aplicacao).hasSingleBean(AgendaDaVerificacao.class));
    }

    @Test
    void desligadaSemAPropriedadeOuComFalse() {
        contexto.run(aplicacao -> assertThat(aplicacao).doesNotHaveBean(AgendaDaVerificacao.class));
        contexto.withPropertyValues("metricas.custo.verificar-automaticamente=false")
                .run(aplicacao -> assertThat(aplicacao).doesNotHaveBean(AgendaDaVerificacao.class));
    }

    /** Uma falha fica no log, e a próxima conferência tenta de novo. */
    @Test
    void falhaNaoDerrubaOAgendamento() {
        when(verificacao.verificar(any(Instant.class))).thenThrow(new IllegalStateException("Banco fora do ar"));

        new AgendaDaVerificacao(verificacao).verificarAgora();

        verify(verificacao).verificar(any(Instant.class));
    }
}
