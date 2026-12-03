package br.ufg.inf.labsimulacoes.metricas.infraestrutura;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import br.ufg.inf.labsimulacoes.InfraestruturaDeTeste;
import br.ufg.inf.labsimulacoes.LimpezaSemGatilhos;
import br.ufg.inf.labsimulacoes.sessoes.DadosDeSessao;
import br.ufg.inf.labsimulacoes.sessoes.DadosDeSessao.VersaoNoBanco;
import br.ufg.inf.labsimulacoes.sessoes.aplicacao.AplicacaoDoQuiz;
import br.ufg.inf.labsimulacoes.sessoes.aplicacao.InicioDeSessao;
import br.ufg.inf.labsimulacoes.sessoes.dominio.RespostasDaQuestao;
import br.ufg.inf.labsimulacoes.sessoes.dominio.ResultadoDoQuiz;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * (f) A regra "acerto = contagem da alternativa correta" está em dois lugares: em Sessões, que monta o QuizRegistrado,
 * e no SQL do backfill. Para os mesmos dados, gravados pela AplicacaoDoQuiz, as duas contas dão a mesma linha em
 * metrica_quiz. O backfill roda numa transação desfeita no fim, para não mexer no banco dos outros testes. Usa o
 * mesmo contexto do AplicacaoDoQuizTest.
 */
@SpringBootTest(properties = "lab.teste.contexto=aplicacao-do-quiz")
@Import(InfraestruturaDeTeste.class)
class QuizDoBackfillComoOEventoTest {

    private static final String LINHA =
            "SELECT presentes, questoes, respostas, acertos, registrado_em FROM metrica_quiz WHERE sessao_id = ?";

    @Autowired
    private InicioDeSessao inicio;

    @Autowired
    private AplicacaoDoQuiz aplicacao;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private DataSource dataSource;

    @Autowired
    private TransactionTemplate transacao;

    @Autowired
    private StringRedisTemplate redis;

    /** O que o teste criou, para a limpeza; nulos até serem criados. */
    private final List<Long> usuarios = new ArrayList<>();
    private Long cenarioId;
    private Long turma;
    private Long sessao;
    /** A habilidade dos dados de teste; só sai se o teste a pôs no catálogo. */
    private static final String HABILIDADE = "EF08HI03";
    private boolean habilidadeJaExistia = true;

    /**
     * Apaga tudo o que o teste confirmou, depois de as entregas do quiz terminarem. A versão aprovada e o quiz dela
     * são imutáveis (RN-08) e saem pela {@link LimpezaSemGatilhos}, com o cenário e as usuárias.
     */
    @AfterEach
    void limpar() {
        SecurityContextHolder.clearContext();
        if (sessao != null) {
            String padrao = "%\"sessaoId\":" + sessao + ",%";
            await().atMost(Duration.ofSeconds(20)).until(() -> jdbc.queryForObject(
                    "SELECT count(*) FROM event_publication WHERE completion_date IS NULL AND serialized_event LIKE ?",
                    Integer.class, padrao) == 0);
            jdbc.update("DELETE FROM event_publication WHERE serialized_event LIKE ?", padrao);
            jdbc.update("DELETE FROM metrica_quiz WHERE sessao_id = ?", sessao);
            jdbc.update("DELETE FROM resultado_quiz WHERE sessao_id = ?", sessao);
            jdbc.update("DELETE FROM evento_sessao WHERE sessao_id = ?", sessao);
            jdbc.update("DELETE FROM sessao WHERE id = ?", sessao);
            redis.delete("sessao:" + sessao + ":estado");
        }
        if (turma != null) {
            jdbc.update("DELETE FROM turma WHERE id = ?", turma);
        }
        LimpezaSemGatilhos.apagar(jdbc, transacao, banco -> {
            if (cenarioId != null) {
                LimpezaSemGatilhos.apagarCenarios(banco, cenarioId);
            }
            LimpezaSemGatilhos.apagarUsuarios(banco, usuarios.toArray(Long[]::new));
        });
        if (!habilidadeJaExistia) {
            LimpezaSemGatilhos.apagarHabilidadeSemUso(jdbc, HABILIDADE);
        }
        assertThat(jdbc.queryForObject("""
                SELECT (SELECT count(*) FROM sessao WHERE id = ?) + (SELECT count(*) FROM cenario WHERE id = ?)
                     + (SELECT count(*) FROM cenario_versao WHERE cenario_id = ?) + (SELECT count(*) FROM usuario WHERE id = ANY (?))
                     + (SELECT count(*) FROM metrica_quiz WHERE sessao_id = ?)""",
                Integer.class, sessao, cenarioId, cenarioId, usuarios.toArray(Long[]::new), sessao))
                .as("nada do que o teste criou fica no banco").isZero();
    }

    @Test
    void backfillSomaOQuizComoOEvento() {
        habilidadeJaExistia = LimpezaSemGatilhos.habilidadeExiste(jdbc, HABILIDADE);
        var dados = new DadosDeSessao(jdbc);
        String professora = dados.usuario("PROFESSOR");
        long autora = dados.idDe(dados.usuario("PROFESSOR"));
        long curadora = dados.idDe(dados.usuario("CURADOR"));
        usuarios.addAll(List.of(dados.idDe(professora), autora, curadora));
        // Com um buraco na ordem gravada: a posição da questão não é a coluna ordem.
        VersaoNoBanco cenario = dados.cenarioAprovadoComQuiz(autora, curadora, 1, 2, 4);
        cenarioId = cenario.cenarioId();
        turma = dados.turma();
        SecurityContextHolder.getContext()
                .setAuthentication(new TestingAuthenticationToken(professora, null, "ROLE_PROFESSOR"));
        sessao = inicio.iniciar(turma, cenario.cenarioId()).id();
        long sessao = this.sessao;
        aplicacao.registrar(sessao, new ResultadoDoQuiz(30, List.of(respostas(1, 12, 8, 5, 3), respostas(3, 20, 4, 2, 2))));
        aplicacao.registrar(sessao, new ResultadoDoQuiz(
                29, List.of(respostas(1, 11, 8, 5, 3), respostas(2, 1, 2, 3, 4), respostas(3, 9, 4, 2, 0))));

        await().atMost(Duration.ofSeconds(20)).until(() -> jdbc.queryForList(LINHA, sessao).stream()
                .anyMatch(linha -> Integer.valueOf(29).equals(linha.get("presentes"))));
        Map<String, Object> peloEvento = jdbc.queryForMap(LINHA, sessao);

        AtomicReference<Map<String, Object>> peloBackfill = new AtomicReference<>();
        transacao.executeWithoutResult(status -> {
            jdbc.update("DELETE FROM metrica_quiz WHERE sessao_id = ?", sessao);
            ScriptUtils.executeSqlScript(
                    DataSourceUtils.getConnection(dataSource), new ClassPathResource(BackfillDasMetricasTest.BACKFILL));
            peloBackfill.set(jdbc.queryForMap(LINHA, sessao));
            status.setRollbackOnly();
        });

        assertThat(peloEvento)
                .containsEntry("presentes", 29)
                .containsEntry("questoes", 3)
                .containsEntry("respostas", 52)
                .containsEntry("acertos", 21);
        assertThat(peloBackfill.get()).isEqualTo(peloEvento);
    }

    private static RespostasDaQuestao respostas(int questao, Integer... porAlternativa) {
        return new RespostasDaQuestao(questao, List.of(porAlternativa));
    }
}
