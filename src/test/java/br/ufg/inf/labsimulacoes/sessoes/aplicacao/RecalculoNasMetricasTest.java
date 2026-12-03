package br.ufg.inf.labsimulacoes.sessoes.aplicacao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import br.ufg.inf.labsimulacoes.InfraestruturaDeTeste;
import br.ufg.inf.labsimulacoes.LimpezaSemGatilhos;
import br.ufg.inf.labsimulacoes.eventos.RegistroDaSessaoAtualizado;
import br.ufg.inf.labsimulacoes.sessoes.DadosDeSessao;
import br.ufg.inf.labsimulacoes.sessoes.dominio.Sessoes;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * RF-31: a sessão encerrada antes do RF-29 nunca publicou o encerramento. Quando a retenção calcula os contadores
 * dela, o {@link RegistroDaSessaoAtualizado} sai na mesma transação, e as métricas passam a ter a sessão. Com o
 * PostgreSQL real e sem {@code @Transactional}, porque o ouvinte de Métricas só recebe o evento depois da
 * confirmação; cada teste usa uma sessão própria. Usa o mesmo contexto do {@link EncerramentoComRegistroTest}.
 */
@SpringBootTest(properties = "lab.teste.contexto=tempo-da-sessao")
@Import(InfraestruturaDeTeste.class)
class RecalculoNasMetricasTest {

    private static final Instant AGORA = Instant.now().truncatedTo(ChronoUnit.MICROS);
    private static final Instant INICIO = AGORA.minus(Duration.ofDays(30));
    private static final Instant FIM = INICIO.plus(Duration.ofMinutes(20));

    @Autowired
    private RetencaoDaSessao retencao;

    @Autowired
    private Sessoes sessoes;

    @Autowired
    private TransactionTemplate transacao;

    @Autowired
    private JdbcTemplate jdbc;

    private long sessao;
    private long professora;
    private long curadora;
    private long cenario;
    private long turma;
    /** A habilidade dos dados de teste; só sai se o teste a pôs no catálogo. */
    private static final String HABILIDADE = "EF08HI03";
    private boolean habilidadeJaExistia = true;

    /** Encerrada há 30 dias, como antes do RF-29: sem nota nem contadores, com duas perguntas da turma. */
    @BeforeEach
    void sessaoAntigaSemContadores() {
        habilidadeJaExistia = LimpezaSemGatilhos.habilidadeExiste(jdbc, HABILIDADE);
        var dados = new DadosDeSessao(jdbc);
        professora = dados.idDe(dados.usuario("PROFESSOR"));
        curadora = dados.idDe(dados.usuario("CURADOR"));
        var aprovado = dados.cenarioAprovado(professora, curadora);
        cenario = aprovado.cenarioId();
        turma = dados.turma();
        sessao = jdbc.queryForObject("""
                INSERT INTO sessao (professor_id, turma_id, cenario_versao_id, limite_perguntas, status, iniciada_em,
                                    encerrada_em)
                VALUES (?, ?, ?, 40, 'ENCERRADA', ?, ?) RETURNING id""",
                Long.class, professora, turma, aprovado.versaoId(), INICIO.atOffset(ZoneOffset.UTC),
                FIM.atOffset(ZoneOffset.UTC));
        dados.mensagem(sessao, "TURMA", "Quem inventou o avião?", INICIO.plusSeconds(60));
        dados.mensagem(sessao, "TURMA", "E depois?", INICIO.plusSeconds(120));
    }

    /**
     * Apaga tudo o que o teste confirmou, depois de as entregas terminarem. A versão aprovada é imutável (RN-08) e
     * sai pela {@link LimpezaSemGatilhos}, com o cenário e as usuárias.
     */
    @AfterEach
    void limpar() {
        String padrao = "%\"sessaoId\":" + sessao + ",%";
        await().atMost(Duration.ofSeconds(20)).until(() -> jdbc.queryForObject(
                "SELECT count(*) FROM event_publication WHERE completion_date IS NULL AND serialized_event LIKE ?",
                Integer.class, padrao) == 0);
        jdbc.update("DELETE FROM event_publication WHERE serialized_event LIKE ?", padrao);
        jdbc.update("DELETE FROM metrica_sessao WHERE sessao_id = ?", sessao);
        jdbc.update("DELETE FROM mensagem WHERE sessao_id = ?", sessao);
        jdbc.update("DELETE FROM evento_sessao WHERE sessao_id = ?", sessao);
        jdbc.update("DELETE FROM sessao WHERE id = ?", sessao);
        jdbc.update("DELETE FROM turma WHERE id = ?", turma);
        LimpezaSemGatilhos.apagar(jdbc, transacao, banco -> {
            LimpezaSemGatilhos.apagarCenarios(banco, cenario);
            LimpezaSemGatilhos.apagarUsuarios(banco, professora, curadora);
        });
        if (!habilidadeJaExistia) {
            LimpezaSemGatilhos.apagarHabilidadeSemUso(jdbc, HABILIDADE);
        }
        assertThat(jdbc.queryForObject("""
                SELECT (SELECT count(*) FROM sessao WHERE id = ?) + (SELECT count(*) FROM cenario WHERE id = ?)
                     + (SELECT count(*) FROM cenario_versao WHERE cenario_id = ?) + (SELECT count(*) FROM usuario WHERE id IN (?, ?))
                     + (SELECT count(*) FROM metrica_sessao WHERE sessao_id = ?)""",
                Integer.class, sessao, cenario, cenario, professora, curadora, sessao))
                .as("nada do que o teste criou fica no banco").isZero();
    }

    /** (c) O recálculo da retenção cria a linha da sessão antiga nas métricas, sem a nota. */
    @Test
    void recalculoDaRetencaoCriaALinhaDaSessaoAntiga() {
        transacao.executeWithoutResult(status -> retencao.conferir(sessao, AGORA));

        assertThat(publicados()).singleElement().asString()
                .contains("\"perguntasDaTurma\":2,").contains("\"respostasDaIa\":0,");
        await().atMost(Duration.ofSeconds(20)).until(() -> !linhaNasMetricas().isEmpty());
        Map<String, Object> linha = linhaNasMetricas().getFirst();
        assertThat(linha)
                .containsEntry("engajamento", null)
                .containsEntry("perguntas_turma", 2)
                .containsEntry("respostas_ia", 0)
                .containsEntry("duracao_efetiva_seg", 20 * 60)
                .containsEntry("tempo_pausa_seg", 0);
        assertThat(((Timestamp) linha.get("iniciada_em")).toInstant()).isEqualTo(INICIO);
        assertThat(((Timestamp) linha.get("encerrada_em")).toInstant()).isEqualTo(FIM);
        assertThat(((Timestamp) linha.get("atualizado_em")).toInstant()).isEqualTo(AGORA).isAfter(FIM);
    }

    /** (f) Desfeita a transação da retenção, nada fica: nem os contadores, nem a publicação, nem a linha. */
    @Test
    void recalculoDesfeitoNaoPublica() {
        transacao.executeWithoutResult(status -> {
            assertThat(retencao.conferir(sessao, AGORA).contadoresCalculados()).isTrue();
            assertThat(publicados()).as("dentro da transação").hasSize(1);
            status.setRollbackOnly();
        });

        assertThat(publicados()).isEmpty();
        assertThat(jdbc.queryForObject("SELECT perguntas_turma IS NULL FROM sessao WHERE id = ?", Boolean.class, sessao))
                .isTrue();
        assertThat(linhaNasMetricas()).isEmpty();
    }

    // ---------------------------------------------------------------------------------------------
    // No máximo um RegistroDaSessaoAtualizado por sessão (premissa de EventosDaSessao.atualizacao)
    // ---------------------------------------------------------------------------------------------

    /**
     * As duas fontes do evento não se cruzam. A resposta que chega depois do encerramento só soma, e só publica, na
     * sessão com contadores: na sessão antiga, sem eles, o UPDATE não pega nenhuma linha. A outra metade, a retenção
     * que não publica na sessão com contadores, está em {@link RetencaoDaSessaoTest#apagaAConversaDaEncerradaComContadores}.
     */
    @Test
    void respostaTardiaNaoSomaNemPublicaNaSessaoSemContadores() {
        Boolean somou = transacao.execute(status -> sessoes.somarRespostaDepoisDoEncerramento(sessao));

        assertThat(somou).isFalse();
        assertThat(jdbc.queryForObject("SELECT respostas_ia IS NULL FROM sessao WHERE id = ?", Boolean.class, sessao))
                .isTrue();
        assertThat(publicados()).isEmpty();
    }

    /**
     * A retenção publica uma vez só: depois de calcular os contadores, a sessão os tem, e a execução seguinte não
     * calcula nem publica de novo. Que a sessão encerrada não recebe resposta nova, e que há uma resposta por vez,
     * está em {@code SessaoTest} (sessão encerrada recusa {@code aceitarResposta}) e no {@code RetomadaAposFalhaTest}
     * ({@code RespostaEmAndamento}).
     */
    @Test
    void retencaoPublicaUmaVezSoPorSessao() {
        transacao.executeWithoutResult(status -> retencao.conferir(sessao, AGORA));
        transacao.executeWithoutResult(status ->
                assertThat(retencao.conferir(sessao, AGORA.plus(Duration.ofDays(1))).contadoresCalculados()).isFalse());

        assertThat(publicados()).hasSize(1);
    }

    private List<String> publicados() {
        return jdbc.queryForList("""
                SELECT serialized_event FROM event_publication WHERE event_type = ? AND serialized_event LIKE ?""",
                String.class, RegistroDaSessaoAtualizado.class.getName(), "%\"sessaoId\":" + sessao + ",%");
    }

    private List<Map<String, Object>> linhaNasMetricas() {
        return jdbc.queryForList("""
                SELECT engajamento::int AS engajamento, perguntas_turma, respostas_ia, duracao_efetiva_seg,
                       tempo_pausa_seg, iniciada_em, encerrada_em, atualizado_em
                FROM metrica_sessao WHERE sessao_id = ?""", sessao);
    }
}
