package br.ufg.inf.labsimulacoes.metricas.aplicacao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;

import br.ufg.inf.labsimulacoes.InfraestruturaDeTeste;
import br.ufg.inf.labsimulacoes.eventos.SessaoEncerrada;
import br.ufg.inf.labsimulacoes.metricas.dominio.SessoesMedidas;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.modulith.events.IncompleteEventPublications;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * (h) Uma falha na gravação não perde o encerramento: o evento fica pendente no registro de publicação do Spring
 * Modulith e, reprocessado, chega às métricas. Na aplicação, o reprocessamento acontece ao reiniciar
 * ({@code republish-outstanding-events-on-restart}); aqui ele é pedido direto ao registro. Contexto só deste
 * teste, por causa do spy na porta de persistência.
 */
@SpringBootTest(properties = "lab.teste.contexto=metricas-falha")
@Import(InfraestruturaDeTeste.class)
class FalhaNaGravacaoDaSessaoTest {

    private static final Duration ESPERA = Duration.ofSeconds(20);

    @MockitoSpyBean
    private SessoesMedidas sessoes;

    @Autowired
    private IncompleteEventPublications pendentes;

    @Autowired
    private ApplicationEventPublisher eventos;

    @Autowired
    private TransactionTemplate transacao;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void falhaNaGravacaoDeixaOEventoPendenteEOReprocessamentoGrava() {
        long id = System.nanoTime() % 1_000_000_000L;
        doThrow(new IllegalStateException("Falha simulada na gravação das métricas"))
                .doCallRealMethod()
                .when(sessoes)
                .gravar(any());

        transacao.executeWithoutResult(status -> eventos.publishEvent(
                OuvinteDaSessaoEncerradaTest.evento(id, SessaoEncerrada.Tipo.SIMULACAO, 4, 5, 4, 900, 60,
                        Instant.now())));

        verify(sessoes, timeout(ESPERA.toMillis())).gravar(any());
        assertThat(linhas(id)).as("nada gravado na falha").isZero();
        await().atMost(ESPERA).until(() -> publicacoes(id, "completion_date IS NULL") == 1);
        assertThat(publicacoes(id, "completion_date IS NOT NULL")).isZero();

        pendentes.resubmitIncompletePublications(publicacao ->
                publicacao.getEvent() instanceof SessaoEncerrada evento && evento.sessaoId() == id);

        await().atMost(ESPERA).until(() -> linhas(id) == 1);
        await().atMost(ESPERA).until(() -> publicacoes(id, "completion_date IS NOT NULL") == 1);
        assertThat(publicacoes(id, "completion_date IS NULL")).isZero();
    }

    private int linhas(long id) {
        return jdbc.queryForObject("SELECT count(*) FROM metrica_sessao WHERE sessao_id = ?", Integer.class, id);
    }

    private int publicacoes(long id, String situacao) {
        return jdbc.queryForObject("""
                SELECT count(*) FROM event_publication
                WHERE listener_id LIKE '%OuvinteDaSessaoEncerrada%' AND serialized_event LIKE ?""" + " AND " + situacao,
                Integer.class, "%\"sessaoId\":" + id + ",%");
    }
}
