package br.ufg.inf.labsimulacoes;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.actuate.health.CompositeHealth;
import org.springframework.boot.actuate.health.HealthEndpoint;
import org.springframework.boot.actuate.health.Status;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.scheduling.annotation.ScheduledAnnotationBeanPostProcessor;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

@SpringBootTest
@Import(InfraestruturaDeTeste.class)
class LabSimulacoesApplicationTests {

    @Autowired
    private HealthEndpoint saude;

    @Autowired
    private ApplicationContext contexto;

    @Test
    void contextoSobeConectadoAoBancoEAoRedis() {
        CompositeHealth resultado = (CompositeHealth) saude.health();

        assertThat(resultado.getStatus()).isEqualTo(Status.UP);
        assertThat(resultado.getComponents()).containsKeys("db", "redis");
    }

    /** O agendamento está ligado, mas as tarefas agendadas ficam desligadas nos testes pelas suas propriedades. */
    @Test
    void agendamentoLigadoSemAsTarefasAgendadas() {
        assertThat(contexto.getBeanNamesForType(ScheduledAnnotationBeanPostProcessor.class)).isNotEmpty();
        assertThat(contexto.containsBean("agendaDaVerificacao")).isFalse();
        assertThat(contexto.containsBean("agendaDaRetencao")).isFalse();
    }

    /** Uma thread por tarefa agendada: a retenção das conversas não segura a conferência do custo diário. */
    @Test
    void agendamentoTemUmaThreadPorTarefa() {
        ThreadPoolTaskScheduler agendador = contexto.getBean(ThreadPoolTaskScheduler.class);

        assertThat(agendador.getScheduledThreadPoolExecutor().getCorePoolSize()).isEqualTo(2);
    }
}
