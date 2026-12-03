package br.ufg.inf.labsimulacoes.metricas.aplicacao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;

import br.ufg.inf.labsimulacoes.InfraestruturaDeTeste;
import br.ufg.inf.labsimulacoes.eventos.CenarioAprovado;
import br.ufg.inf.labsimulacoes.metricas.dominio.VersoesMedidas;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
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
 * (d) Uma falha na gravação não perde a aprovação: o evento fica pendente no registro de publicação do Spring
 * Modulith e, reprocessado, chega às métricas. Na aplicação, o reprocessamento acontece ao reiniciar; aqui ele é
 * pedido direto ao registro. Contexto só deste teste, por causa do spy na porta de persistência.
 */
@SpringBootTest(properties = "lab.teste.contexto=metricas-falha-versao")
@Import(InfraestruturaDeTeste.class)
class FalhaNaGravacaoDaVersaoTest {

    private static final Duration ESPERA = Duration.ofSeconds(20);

    @MockitoSpyBean
    private VersoesMedidas versoes;

    @Autowired
    private IncompleteEventPublications pendentes;

    @Autowired
    private ApplicationEventPublisher eventos;

    @Autowired
    private TransactionTemplate transacao;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void falhaNaGravacaoDeixaAAprovacaoPendenteEOReprocessamentoGrava() {
        long versao = System.nanoTime() % 1_000_000_000L;
        long cenario = versao + 1;
        OuvinteDoCenarioAprovadoTest.garantirCurador(jdbc);
        doThrow(new IllegalStateException("Falha simulada na gravação das métricas"))
                .doCallRealMethod()
                .when(versoes)
                .ligar(any());

        transacao.executeWithoutResult(status ->
                eventos.publishEvent(OuvinteDoCenarioAprovadoTest.aprovado(cenario, versao, Instant.now())));

        verify(versoes, timeout(ESPERA.toMillis())).ligar(any());
        assertThat(linhas(versao)).as("nada gravado na falha").isZero();
        await().atMost(ESPERA).until(() -> publicacoes(versao, "completion_date IS NULL") == 1);
        assertThat(publicacoes(versao, "completion_date IS NOT NULL")).isZero();

        pendentes.resubmitIncompletePublications(publicacao ->
                publicacao.getEvent() instanceof CenarioAprovado evento && evento.versaoId() == versao);

        await().atMost(ESPERA).until(() -> linhas(versao) == 1);
        await().atMost(ESPERA).until(() -> publicacoes(versao, "completion_date IS NOT NULL") == 1);
        assertThat(publicacoes(versao, "completion_date IS NULL")).isZero();
        assertThat(jdbc.queryForObject("SELECT cenario_id FROM metrica_versao WHERE versao_id = ?", Long.class, versao))
                .isEqualTo(cenario);
        OuvinteDoCenarioAprovadoTest.limparAprovacoes(jdbc, transacao, List.of(versao));
    }

    private int linhas(long versao) {
        return jdbc.queryForObject("SELECT count(*) FROM metrica_versao WHERE versao_id = ?", Integer.class, versao);
    }

    private int publicacoes(long versao, String situacao) {
        return jdbc.queryForObject("""
                SELECT count(*) FROM event_publication
                WHERE listener_id LIKE '%OuvinteDoCenarioAprovado%' AND serialized_event LIKE ?""" + " AND " + situacao,
                Integer.class, "%\"versaoId\":" + versao + ",%");
    }
}
