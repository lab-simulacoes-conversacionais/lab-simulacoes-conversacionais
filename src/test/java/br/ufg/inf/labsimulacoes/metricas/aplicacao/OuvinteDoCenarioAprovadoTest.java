package br.ufg.inf.labsimulacoes.metricas.aplicacao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import br.ufg.inf.labsimulacoes.InfraestruturaDeTeste;
import br.ufg.inf.labsimulacoes.LimpezaSemGatilhos;
import br.ufg.inf.labsimulacoes.eventos.CenarioAprovado;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * RF-31: cada versão aprovada chega às métricas pelo {@link CenarioAprovado}, publicado como Cenários publica, dentro
 * de uma transação. O ouvinte roda depois da confirmação, em outra thread; cada teste usa versões próprias e espera
 * as entregas terminarem no registro de publicação. Usa o mesmo contexto do {@link OuvinteDaSessaoEncerradaTest}.
 */
@SpringBootTest(properties = "lab.teste.contexto=metricas")
@Import(InfraestruturaDeTeste.class)
@ExtendWith(OutputCaptureExtension.class)
class OuvinteDoCenarioAprovadoTest {

    /** As versões e os cenários não precisam existir em Cenários: Métricas guarda só os ids. */
    private static final AtomicLong ID = new AtomicLong(System.nanoTime() % 1_000_000_000L);

    /** Quem aprovou, fácil de achar no log, para provar que não aparece. */
    private static final long CURADOR = 765_432_109_876L;

    private static final Duration ESPERA = Duration.ofSeconds(20);
    private static final Instant APROVACAO = Instant.now().truncatedTo(ChronoUnit.MICROS).minus(Duration.ofDays(3));

    @Autowired
    private ApplicationEventPublisher eventos;

    @Autowired
    private TransactionTemplate transacao;

    @Autowired
    private JdbcTemplate jdbc;

    /** As versões publicadas pelo teste, para a limpeza. */
    private final List<Long> versoes = new ArrayList<>();

    @BeforeEach
    void curadorExiste() {
        garantirCurador(jdbc);
    }

    @AfterEach
    void limpar() {
        limparAprovacoes(jdbc, transacao, versoes);
    }

    /**
     * Apaga o que as aprovações do teste deixaram, depois de todas as entregas terminarem (Métricas e o log de
     * auditoria): as linhas de metrica_versao, as publicações, o log em nome da curadora e a própria curadora. O log
     * não pode ser apagado pela aplicação (RN-35), então sai pela {@link LimpezaSemGatilhos}.
     */
    static void limparAprovacoes(JdbcTemplate jdbc, TransactionTemplate transacao, List<Long> versoes) {
        // Cada versão uma vez: o teste da reentrega publica a mesma versão duas vezes.
        for (long versao : new LinkedHashSet<>(versoes)) {
            String publicacoes = "SELECT count(*) FROM event_publication WHERE event_type LIKE '%.CenarioAprovado'"
                    + " AND serialized_event LIKE ?";
            String padrao = "%\"versaoId\":" + versao + ",%";
            await().atMost(ESPERA).until(() -> {
                int todas = jdbc.queryForObject(publicacoes, Integer.class, padrao);
                int pendentes = jdbc.queryForObject(publicacoes + " AND completion_date IS NULL", Integer.class, padrao);
                return todas >= 2 && pendentes == 0;
            });
            jdbc.update("DELETE FROM event_publication WHERE event_type LIKE '%.CenarioAprovado' AND serialized_event LIKE ?",
                    padrao);
        }
        jdbc.update("DELETE FROM metrica_versao WHERE versao_id = ANY (?)", (Object) versoes.toArray(Long[]::new));
        LimpezaSemGatilhos.apagar(jdbc, transacao, banco -> LimpezaSemGatilhos.apagarUsuarios(banco, CURADOR));
        assertThat(jdbc.queryForObject(
                        "SELECT (SELECT count(*) FROM usuario WHERE id = ?) + (SELECT count(*) FROM log_auditoria"
                                + " WHERE usuario_id = ?) + (SELECT count(*) FROM metrica_versao WHERE versao_id = ANY (?))",
                        Integer.class, CURADOR, CURADOR, versoes.toArray(Long[]::new)))
                .as("nada do que o teste criou fica no banco").isZero();
    }

    /**
     * O log de auditoria também escuta a aprovação e guarda o curador (RN-35), com chave estrangeira para o usuário:
     * ele precisa existir. O id é fixo e grande, longe da sequência, para ser fácil de achar no log.
     */
    static void garantirCurador(JdbcTemplate jdbc) {
        jdbc.update("""
                INSERT INTO usuario (id, nome, email, senha_hash) VALUES (?, 'Curadora', 'curadora-metricas@escola.test', 'hash')
                ON CONFLICT (id) DO NOTHING""", CURADOR);
    }

    /** (a) e (e) A versão nova grava a ligação com o cenário, e quem aprovou não chega ao log. */
    @Test
    void versaoNovaGravaALigacaoComOCenario(CapturedOutput saida) {
        long cenario = ID.incrementAndGet();
        long versao = ID.incrementAndGet();

        publicar(aprovado(cenario, versao, APROVACAO));
        aguardarEntregas(versao, 1);

        Map<String, Object> linha = linha(versao);
        assertThat(linha).containsEntry("cenario_id", cenario);
        assertThat(((Timestamp) linha.get("atualizado_em")).toInstant()).isEqualTo(APROVACAO);
        assertThat(saida.getAll()).doesNotContain(String.valueOf(CURADOR));
    }

    /** (b) A reentrega deixa uma linha só, igual à da primeira entrega, inclusive a data. */
    @Test
    void reentregaDeixaUmaLinhaInalterada() {
        long cenario = ID.incrementAndGet();
        long versao = ID.incrementAndGet();
        CenarioAprovado evento = aprovado(cenario, versao, APROVACAO);
        publicar(evento);
        aguardarEntregas(versao, 1);
        Map<String, Object> primeira = linha(versao);

        publicar(evento);
        aguardarEntregas(versao, 2);

        assertThat(jdbc.queryForObject("SELECT count(*) FROM metrica_versao WHERE versao_id = ?", Integer.class, versao))
                .isEqualTo(1);
        assertThat(linha(versao)).isEqualTo(primeira);
    }

    /** (c) Duas versões do mesmo cenário, uma depois da outra, ficam em duas linhas com o mesmo cenário. */
    @Test
    void duasVersoesDoMesmoCenarioFicamEmDuasLinhas() {
        long cenario = ID.incrementAndGet();
        long primeira = ID.incrementAndGet();
        long segunda = ID.incrementAndGet();

        publicar(aprovado(cenario, primeira, APROVACAO));
        publicar(aprovado(cenario, segunda, APROVACAO.plus(Duration.ofDays(1))));
        aguardarEntregas(primeira, 1);
        aguardarEntregas(segunda, 1);

        assertThat(jdbc.queryForList(
                        "SELECT versao_id FROM metrica_versao WHERE cenario_id = ? ORDER BY versao_id", Long.class,
                        cenario))
                .containsExactly(primeira, segunda);
    }

    // ---------------------------------------------------------------------------------------------

    static CenarioAprovado aprovado(long cenario, long versao, Instant em) {
        return new CenarioAprovado(cenario, versao, CURADOR, em);
    }

    private void publicar(Object evento) {
        if (evento instanceof CenarioAprovado aprovado) {
            versoes.add(aprovado.versaoId());
        }
        transacao.executeWithoutResult(status -> eventos.publishEvent(evento));
    }

    /** O ouvinte de Métricas terminou tantas entregas da aprovação desta versão. */
    private void aguardarEntregas(long versao, int entregas) {
        await().atMost(ESPERA).until(() -> jdbc.queryForObject("""
                SELECT count(*) FROM event_publication
                WHERE listener_id LIKE '%OuvinteDoCenarioAprovado%' AND completion_date IS NOT NULL
                  AND serialized_event LIKE ?""", Integer.class, "%\"versaoId\":" + versao + ",%")
                >= entregas);
    }

    private Map<String, Object> linha(long versao) {
        return jdbc.queryForMap("SELECT cenario_id, atualizado_em FROM metrica_versao WHERE versao_id = ?", versao);
    }
}
