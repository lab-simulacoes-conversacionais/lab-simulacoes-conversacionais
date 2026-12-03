package br.ufg.inf.labsimulacoes.metricas.aplicacao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;

import br.ufg.inf.labsimulacoes.InfraestruturaDeTeste;
import br.ufg.inf.labsimulacoes.eventos.SinalizacaoTriada;
import br.ufg.inf.labsimulacoes.metricas.dominio.SinalizacoesMedidas;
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
 * (g) Uma falha na gravação não perde a triagem: o evento fica pendente no registro de publicação do Spring Modulith
 * e, reprocessado, chega às métricas. Na aplicação, o reprocessamento acontece ao reiniciar; aqui ele é pedido direto
 * ao registro. Contexto só deste teste, por causa do spy na porta de persistência.
 */
@SpringBootTest(properties = "lab.teste.contexto=metricas-falha-sinalizacao")
@Import(InfraestruturaDeTeste.class)
class FalhaNaGravacaoDaSinalizacaoTest {

    private static final Duration ESPERA = Duration.ofSeconds(20);

    @MockitoSpyBean
    private SinalizacoesMedidas sinalizacoes;

    @Autowired
    private IncompleteEventPublications pendentes;

    @Autowired
    private ApplicationEventPublisher eventos;

    @Autowired
    private TransactionTemplate transacao;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void falhaNaGravacaoDeixaATriagemPendenteEOReprocessamentoGrava() {
        long id = System.nanoTime() % 1_000_000_000L;
        doThrow(new IllegalStateException("Falha simulada na gravação das métricas"))
                .doCallRealMethod()
                .when(sinalizacoes)
                .triar(any());

        transacao.executeWithoutResult(status -> eventos.publishEvent(
                OuvinteDasSinalizacoesTest.triada(id, "CONFIRMADA", "GRAVE", Instant.now())));

        verify(sinalizacoes, timeout(ESPERA.toMillis())).triar(any());
        assertThat(linhas(id)).as("nada gravado na falha").isZero();
        await().atMost(ESPERA).until(() -> publicacoes(id, "completion_date IS NULL") == 1);
        assertThat(publicacoes(id, "completion_date IS NOT NULL")).isZero();

        pendentes.resubmitIncompletePublications(publicacao ->
                publicacao.getEvent() instanceof SinalizacaoTriada evento && evento.sinalizacaoId() == id);

        await().atMost(ESPERA).until(() -> linhas(id) == 1);
        await().atMost(ESPERA).until(() -> publicacoes(id, "completion_date IS NOT NULL") == 1);
        assertThat(publicacoes(id, "completion_date IS NULL")).isZero();
        assertThat(jdbc.queryForObject(
                        "SELECT situacao FROM metrica_sinalizacao WHERE sinalizacao_id = ?", String.class, id))
                .isEqualTo("CONFIRMADA");
    }

    private int linhas(long id) {
        return jdbc.queryForObject(
                "SELECT count(*) FROM metrica_sinalizacao WHERE sinalizacao_id = ?", Integer.class, id);
    }

    private int publicacoes(long id, String situacao) {
        return jdbc.queryForObject("""
                SELECT count(*) FROM event_publication
                WHERE listener_id LIKE '%OuvinteDasSinalizacoes%' AND serialized_event LIKE ?""" + " AND " + situacao,
                Integer.class, "%\"sinalizacaoId\":" + id + ",%");
    }
}
