package br.ufg.inf.labsimulacoes.metricas.aplicacao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import br.ufg.inf.labsimulacoes.InfraestruturaDeTeste;
import br.ufg.inf.labsimulacoes.eventos.QuizRegistrado;
import br.ufg.inf.labsimulacoes.eventos.QuizRegistrado.Questao;
import br.ufg.inf.labsimulacoes.eventos.SessaoEncerrada;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * RF-31: o resultado do quiz chega às métricas pelo {@link QuizRegistrado}, publicado como Sessões publica, e
 * substitui o anterior inteiro, mesmo menor. O fluxo pelo caso de uso está no AplicacaoDoQuizTest; aqui, a ordem de
 * chegada e a reentrega. Usa o mesmo contexto do {@link OuvinteDaSessaoEncerradaTest}.
 */
@SpringBootTest(properties = "lab.teste.contexto=metricas")
@Import(InfraestruturaDeTeste.class)
class OuvinteDoQuizTest {

    /** As sessões não precisam existir em Sessões: Métricas guarda só o id. */
    private static final AtomicLong SESSAO = new AtomicLong(System.nanoTime() % 1_000_000_000L);

    private static final Duration ESPERA = Duration.ofSeconds(20);
    private static final Instant REGISTRO = Instant.now().truncatedTo(ChronoUnit.MICROS).minus(Duration.ofDays(1));
    private static final Instant CORRECAO = REGISTRO.plus(Duration.ofMinutes(30));

    @Autowired
    private ApplicationEventPublisher eventos;

    @Autowired
    private TransactionTemplate transacao;

    @Autowired
    private JdbcTemplate jdbc;

    /** (a) O ouvinte soma as questões aplicadas. */
    @Test
    void registroGravaASomaDasQuestoes() {
        long id = SESSAO.incrementAndGet();

        publicar(quiz(id, 25, REGISTRO, new Questao(1, 25, 18), new Questao(3, 20, 10)));
        aguardarEntregas(id, 1);

        assertThat(linha(id))
                .containsEntry("presentes", 25)
                .containsEntry("questoes", 2)
                .containsEntry("respostas", 45)
                .containsEntry("acertos", 28);
        assertThat(((Timestamp) linha(id).get("registrado_em")).toInstant()).isEqualTo(REGISTRO);
    }

    /** (b) A correção mais nova que diminui os números substitui a linha inteira, e não fica com o máximo. */
    @Test
    void correcaoMenorSubstituiALinhaInteira() {
        long id = SESSAO.incrementAndGet();
        publicar(quiz(id, 25, REGISTRO, new Questao(1, 25, 18), new Questao(2, 24, 20)));
        aguardarEntregas(id, 1);

        publicar(quiz(id, 22, CORRECAO, new Questao(1, 22, 9)));
        aguardarEntregas(id, 2);

        assertThat(linha(id))
                .containsEntry("presentes", 22)
                .containsEntry("questoes", 1)
                .containsEntry("respostas", 22)
                .containsEntry("acertos", 9);
        assertThat(((Timestamp) linha(id).get("registrado_em")).toInstant()).isEqualTo(CORRECAO);
    }

    /** (c) O registro mais velho que chega depois da correção é ignorado. */
    @Test
    void registroVelhoDepoisDaCorrecaoEIgnorado() {
        long id = SESSAO.incrementAndGet();
        publicar(quiz(id, 22, CORRECAO, new Questao(1, 22, 9)));
        aguardarEntregas(id, 1);
        Map<String, Object> correcao = linha(id);

        publicar(quiz(id, 25, REGISTRO, new Questao(1, 25, 18), new Questao(2, 24, 20)));
        aguardarEntregas(id, 2);

        assertThat(linha(id)).isEqualTo(correcao);
    }

    /** (d) A reentrega do mesmo registro deixa a linha igual. */
    @Test
    void reentregaDeixaALinhaIgual() {
        long id = SESSAO.incrementAndGet();
        QuizRegistrado registro = quiz(id, 25, REGISTRO, new Questao(1, 25, 18));
        publicar(registro);
        aguardarEntregas(id, 1);
        Map<String, Object> primeira = linha(id);

        publicar(registro);
        aguardarEntregas(id, 2);

        assertThat(jdbc.queryForObject("SELECT count(*) FROM metrica_quiz WHERE sessao_id = ?", Integer.class, id))
                .isEqualTo(1);
        assertThat(linha(id)).isEqualTo(primeira);
    }

    // ---------------------------------------------------------------------------------------------

    static QuizRegistrado quiz(long id, int presentes, Instant em, Questao... questoes) {
        return new QuizRegistrado(id, 20, 7, SessaoEncerrada.Tipo.SIMULACAO, presentes, List.of(questoes), em);
    }

    private void publicar(Object evento) {
        transacao.executeWithoutResult(status -> eventos.publishEvent(evento));
    }

    /** O ouvinte de Métricas terminou tantas entregas do quiz desta sessão. */
    private void aguardarEntregas(long id, int entregas) {
        await().atMost(ESPERA).until(() -> jdbc.queryForObject("""
                SELECT count(*) FROM event_publication
                WHERE listener_id LIKE '%OuvinteDoQuiz%' AND completion_date IS NOT NULL
                  AND serialized_event LIKE ?""", Integer.class, "%\"sessaoId\":" + id + ",%")
                >= entregas);
    }

    private Map<String, Object> linha(long id) {
        return jdbc.queryForMap(
                "SELECT presentes, questoes, respostas, acertos, registrado_em FROM metrica_quiz WHERE sessao_id = ?",
                id);
    }
}
