package br.ufg.inf.labsimulacoes.metricas.aplicacao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import br.ufg.inf.labsimulacoes.InfraestruturaDeTeste;
import br.ufg.inf.labsimulacoes.eventos.SinalizacaoRegistrada;
import br.ufg.inf.labsimulacoes.eventos.SinalizacaoTriada;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * RN-29: as sinalizações e as triagens chegam às métricas pelos eventos da Auditoria, publicados como ela publica,
 * dentro de uma transação. Os ouvintes rodam depois da confirmação, em outra thread; por isso cada teste usa
 * sinalizações próprias, sem {@code @Transactional}, e espera as entregas terminarem no registro de publicação antes
 * de conferir. Usa o mesmo contexto do {@link OuvinteDaSessaoEncerradaTest}.
 */
@SpringBootTest(properties = "lab.teste.contexto=metricas")
@Import(InfraestruturaDeTeste.class)
@ExtendWith(OutputCaptureExtension.class)
class OuvinteDasSinalizacoesTest {

    /** As sinalizações e as sessões não precisam existir na Auditoria nem em Sessões: Métricas guarda só os ids. */
    private static final AtomicLong SINALIZACAO = new AtomicLong(System.nanoTime() % 1_000_000_000L);

    private static final long SESSAO = 55;
    private static final long VERSAO = 20;
    /** Quem sinalizou e quem triou, fácil de achar no log, para provar que não aparece. */
    private static final long PESSOA = 876_543_210_987L;

    private static final Duration ESPERA = Duration.ofSeconds(20);
    private static final Instant REGISTRO = Instant.now().truncatedTo(ChronoUnit.MICROS).minus(Duration.ofDays(2));
    private static final Instant TRIAGEM = REGISTRO.plus(Duration.ofDays(1));

    @Autowired
    private ApplicationEventPublisher eventos;

    @Autowired
    private TransactionTemplate transacao;

    @Autowired
    private JdbcTemplate jdbc;

    /** (a) Registro e depois a triagem confirmada: a gravidade final fica, qualquer que seja. */
    @ParameterizedTest
    @ValueSource(strings = {"MODERADA", "GRAVE", "LEVE"})
    void registroEDepoisTriagemConfirmada(String gravidade, CapturedOutput saida) {
        long id = SINALIZACAO.incrementAndGet();

        publicar(registrada(id));
        aguardarEntregas(id, 1);
        assertThat(linha(id))
                .containsEntry("sessao_id", SESSAO)
                .containsEntry("versao_id", VERSAO)
                .containsEntry("situacao", "PENDENTE")
                .containsEntry("gravidade_final", null)
                .containsEntry("triada_em", null);

        publicar(triada(id, "CONFIRMADA", gravidade, TRIAGEM));
        aguardarEntregas(id, 2);

        Map<String, Object> linha = linha(id);
        assertThat(linha)
                .containsEntry("sessao_id", SESSAO)
                .containsEntry("situacao", "CONFIRMADA")
                .containsEntry("gravidade_final", gravidade);
        assertThat(instante(linha, "registrada_em")).isEqualTo(REGISTRO);
        assertThat(instante(linha, "triada_em")).isEqualTo(TRIAGEM);
        assertThat(instante(linha, "atualizado_em")).isEqualTo(TRIAGEM);
        // RN-31: nem quem sinalizou nem quem triou chegam ao log de Métricas.
        assertThat(saida.getAll()).doesNotContain(String.valueOf(PESSOA));
    }

    /**
     * (b) e (d) Ordem invertida: a triagem chega antes do registro, cria a linha ainda sem a sessão, e o registro que
     * chega depois não a volta a pendente. A linha final é a mesma da ordem normal.
     */
    @Test
    void triagemAntesDoRegistroTerminaNaMesmaLinha() {
        long naOrdem = SINALIZACAO.incrementAndGet();
        long invertida = SINALIZACAO.incrementAndGet();
        publicar(registrada(naOrdem));
        aguardarEntregas(naOrdem, 1);
        publicar(triada(naOrdem, "CONFIRMADA", "GRAVE", TRIAGEM));
        aguardarEntregas(naOrdem, 2);

        publicar(triada(invertida, "CONFIRMADA", "GRAVE", TRIAGEM));
        aguardarEntregas(invertida, 1);
        assertThat(linha(invertida))
                .as("só a triagem")
                .containsEntry("sessao_id", null)
                .containsEntry("registrada_em", null)
                .containsEntry("situacao", "CONFIRMADA");
        publicar(registrada(invertida));
        aguardarEntregas(invertida, 2);

        assertThat(linha(invertida)).containsEntry("situacao", "CONFIRMADA").containsEntry("gravidade_final", "GRAVE");
        assertThat(linha(invertida)).isEqualTo(linha(naOrdem));
    }

    /** (c) A descartada fica sem gravidade final, com a data da triagem. */
    @Test
    void triagemDescartadaFicaSemGravidade() {
        long id = SINALIZACAO.incrementAndGet();
        publicar(registrada(id));
        aguardarEntregas(id, 1);

        publicar(triada(id, "DESCARTADA", null, TRIAGEM));
        aguardarEntregas(id, 2);

        assertThat(linha(id)).containsEntry("situacao", "DESCARTADA").containsEntry("gravidade_final", null);
        assertThat(instante(linha(id), "triada_em")).isEqualTo(TRIAGEM);
    }

    /** (e) A reentrega de cada evento deixa a linha igual, inclusive a data da última mudança. */
    @Test
    void reentregaDeCadaEventoDeixaALinhaIgual() {
        long id = SINALIZACAO.incrementAndGet();
        publicar(registrada(id));
        aguardarEntregas(id, 1);
        Map<String, Object> registrada = linha(id);
        publicar(registrada(id));
        aguardarEntregas(id, 2);
        assertThat(linha(id)).as("registro de novo").isEqualTo(registrada);

        SinalizacaoTriada triagem = triada(id, "CONFIRMADA", "MODERADA", TRIAGEM);
        publicar(triagem);
        aguardarEntregas(id, 3);
        Map<String, Object> triada = linha(id);
        publicar(triagem);
        publicar(registrada(id));
        aguardarEntregas(id, 5);

        assertThat(linha(id)).as("triagem e registro de novo").isEqualTo(triada);
    }

    /**
     * (f) Duas triagens diferentes da mesma sinalização, que não deveriam acontecer: vale a mais nova, chegue ela
     * antes ou depois da outra.
     */
    @Test
    void duasTriagensValeAMaisNova() {
        long novaDepois = SINALIZACAO.incrementAndGet();
        long novaAntes = SINALIZACAO.incrementAndGet();
        Instant maisNova = TRIAGEM.plus(Duration.ofHours(1));

        publicar(triada(novaDepois, "DESCARTADA", null, TRIAGEM));
        aguardarEntregas(novaDepois, 1);
        publicar(triada(novaDepois, "CONFIRMADA", "GRAVE", maisNova));
        aguardarEntregas(novaDepois, 2);

        publicar(triada(novaAntes, "CONFIRMADA", "GRAVE", maisNova));
        aguardarEntregas(novaAntes, 1);
        publicar(triada(novaAntes, "DESCARTADA", null, TRIAGEM));
        aguardarEntregas(novaAntes, 2);

        for (long id : new long[] {novaDepois, novaAntes}) {
            assertThat(linha(id)).containsEntry("situacao", "CONFIRMADA").containsEntry("gravidade_final", "GRAVE");
            assertThat(instante(linha(id), "triada_em")).isEqualTo(maisNova);
        }
    }

    // ---------------------------------------------------------------------------------------------

    static SinalizacaoRegistrada registrada(long id) {
        return new SinalizacaoRegistrada(id, SESSAO, VERSAO, "ERRO_HISTORICO", "GRAVE", "PROFESSOR", PESSOA, REGISTRO);
    }

    static SinalizacaoTriada triada(long id, String decisao, String gravidadeFinal, Instant em) {
        return new SinalizacaoTriada(id, VERSAO, decisao, gravidadeFinal, "GRAVE", "PROFESSOR", PESSOA, em);
    }

    private void publicar(Object evento) {
        transacao.executeWithoutResult(status -> eventos.publishEvent(evento));
    }

    /** O ouvinte de Métricas terminou tantas entregas sobre esta sinalização, somando registros e triagens. */
    private void aguardarEntregas(long id, int entregas) {
        await().atMost(ESPERA).until(() -> jdbc.queryForObject("""
                SELECT count(*) FROM event_publication
                WHERE listener_id LIKE '%OuvinteDasSinalizacoes%' AND completion_date IS NOT NULL
                  AND serialized_event LIKE ?""", Integer.class, "%\"sinalizacaoId\":" + id + ",%")
                >= entregas);
    }

    /** A linha sem o id, para comparar a mesma sinalização em ordens diferentes. */
    private Map<String, Object> linha(long id) {
        Map<String, Object> linha = new HashMap<>(jdbc.queryForMap("""
                SELECT sessao_id, versao_id, situacao, gravidade_final, registrada_em, triada_em, atualizado_em
                FROM metrica_sinalizacao WHERE sinalizacao_id = ?""", id));
        return linha;
    }

    private static Instant instante(Map<String, Object> linha, String coluna) {
        return ((Timestamp) linha.get(coluna)).toInstant();
    }
}
