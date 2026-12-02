package br.ufg.inf.labsimulacoes.metricas.infraestrutura;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import br.ufg.inf.labsimulacoes.InfraestruturaDeTeste;
import br.ufg.inf.labsimulacoes.sessoes.DadosDeSessao;
import br.ufg.inf.labsimulacoes.sessoes.DadosDeSessao.VersaoNoBanco;
import br.ufg.inf.labsimulacoes.sessoes.aplicacao.AplicacaoDoQuiz;
import br.ufg.inf.labsimulacoes.sessoes.aplicacao.InicioDeSessao;
import br.ufg.inf.labsimulacoes.sessoes.dominio.RespostasDaQuestao;
import br.ufg.inf.labsimulacoes.sessoes.dominio.ResultadoDoQuiz;
import java.time.Duration;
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

    @AfterEach
    void sair() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void backfillSomaOQuizComoOEvento() {
        var dados = new DadosDeSessao(jdbc);
        String professora = dados.usuario("PROFESSOR");
        // Com um buraco na ordem gravada: a posição da questão não é a coluna ordem.
        VersaoNoBanco cenario = dados.cenarioAprovadoComQuiz(
                dados.idDe(dados.usuario("PROFESSOR")), dados.idDe(dados.usuario("CURADOR")), 1, 2, 4);
        SecurityContextHolder.getContext()
                .setAuthentication(new TestingAuthenticationToken(professora, null, "ROLE_PROFESSOR"));
        long sessao = inicio.iniciar(dados.turma(), cenario.cenarioId()).id();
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
