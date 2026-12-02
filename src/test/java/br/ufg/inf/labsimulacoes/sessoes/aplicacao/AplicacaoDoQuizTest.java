package br.ufg.inf.labsimulacoes.sessoes.aplicacao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.awaitility.Awaitility.await;

import br.ufg.inf.labsimulacoes.InfraestruturaDeTeste;
import br.ufg.inf.labsimulacoes.cenarios.QuestaoAprovada;
import br.ufg.inf.labsimulacoes.eventos.QuizRegistrado;
import br.ufg.inf.labsimulacoes.sessoes.DadosDeSessao;
import br.ufg.inf.labsimulacoes.sessoes.DadosDeSessao.VersaoNoBanco;
import br.ufg.inf.labsimulacoes.sessoes.dominio.ParticipacaoDaTurma;
import br.ufg.inf.labsimulacoes.sessoes.dominio.QuizIndisponivel;
import br.ufg.inf.labsimulacoes.sessoes.dominio.RespostasDaQuestao;
import br.ufg.inf.labsimulacoes.sessoes.dominio.ResultadoDoQuiz;
import br.ufg.inf.labsimulacoes.sessoes.dominio.SessaoNaoEncontrada;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Aplicação do quiz pelo caso de uso, com PostgreSQL e Redis reais (RF-28, RN-27).
 *
 * <p>Sem {@code @Transactional}, como os outros testes da sessão em sala. Confirma versões aprovadas, que não
 * podem ser apagadas (RN-08), então roda num contexto só dele. Cada teste usa turmas e usuários novos.
 */
@SpringBootTest(properties = "lab.teste.contexto=aplicacao-do-quiz")
@Import(InfraestruturaDeTeste.class)
class AplicacaoDoQuizTest {

    @Autowired
    private InicioDeSessao inicio;

    @Autowired
    private ControlesDaSessao controles;

    @Autowired
    private AplicacaoDoQuiz aplicacao;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private TransactionTemplate transacao;

    private DadosDeSessao dados;
    private String professora;
    private long autora;
    private long curadora;
    private long sessao;

    @BeforeEach
    void iniciarSessaoComQuiz() {
        dados = new DadosDeSessao(jdbc);
        professora = dados.usuario("PROFESSOR");
        autora = dados.idDe(dados.usuario("PROFESSOR"));
        curadora = dados.idDe(dados.usuario("CURADOR"));
        VersaoNoBanco cenario = dados.cenarioAprovadoComQuiz(autora, curadora);
        logar(professora, "ROLE_PROFESSOR");
        sessao = inicio.iniciar(dados.turma(), cenario.cenarioId()).id();
    }

    @AfterEach
    void sair() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void quizDaSessaoTrazAsQuestoesDaVersaoSemResultado() {
        QuizDaSessao quiz = aplicacao.quiz(sessao);

        assertThat(quiz.sessaoId()).isEqualTo(sessao);
        assertThat(quiz.questoes()).extracting(QuestaoAprovada::numero).containsExactly(1, 2, 3);
        assertThat(quiz.questoes().get(0)).isEqualTo(new QuestaoAprovada(1, "Questão 1?", "EF08HI03",
                List.of("Alternativa 1", "Alternativa 2", "Alternativa 3", "Alternativa 4"), 0));
        assertThat(quiz.resultado()).isEmpty();
    }

    @Test
    void registroGuardaOsPresentesEAContagemPorAlternativa() {
        var resultado = new ResultadoDoQuiz(25, List.of(respostas(1, 18, 4, 2, 1), respostas(3, 10, 10, 0, 0)));

        QuizDaSessao registrado = aplicacao.registrar(sessao, resultado);

        assertThat(registrado.resultado()).contains(resultado);
        assertThat(aplicacao.quiz(sessao).resultado()).contains(resultado);
        assertThat(jdbc.queryForObject("SELECT presentes FROM sessao WHERE id = ?", Integer.class, sessao)).isEqualTo(25);
        assertThat(contagensNoBanco()).containsExactly(
                Map.of("questao", 1, "alternativa", 1, "quantidade", 18, "correta", true),
                Map.of("questao", 1, "alternativa", 2, "quantidade", 4, "correta", false),
                Map.of("questao", 1, "alternativa", 3, "quantidade", 2, "correta", false),
                Map.of("questao", 1, "alternativa", 4, "quantidade", 1, "correta", false),
                Map.of("questao", 3, "alternativa", 1, "quantidade", 10, "correta", true),
                Map.of("questao", 3, "alternativa", 2, "quantidade", 10, "correta", false),
                Map.of("questao", 3, "alternativa", 3, "quantidade", 0, "correta", false),
                Map.of("questao", 3, "alternativa", 4, "quantidade", 0, "correta", false));
    }

    /** O professor corrige uma contagem: o registro novo substitui o anterior inteiro. */
    @Test
    void novoRegistroSubstituiOAnterior() {
        aplicacao.registrar(sessao, new ResultadoDoQuiz(25, List.of(respostas(1, 18, 4, 2, 1), respostas(2, 1, 1, 1, 1))));
        var corrigido = new ResultadoDoQuiz(24, List.of(respostas(1, 17, 4, 2, 1)));

        aplicacao.registrar(sessao, corrigido);

        assertThat(aplicacao.quiz(sessao).resultado()).contains(corrigido);
        assertThat(contagensNoBanco()).hasSize(4);
    }

    /**
     * RN-27 no banco: os presentes não baixam da maior soma gravada nem ficam nulos por outro caminho, e o
     * resultado gravado continua podendo ser lido.
     */
    @Test
    void presentesNaoBaixamDasRespostasJaGravadas() {
        var resultado = new ResultadoDoQuiz(25, List.of(respostas(1, 18, 4, 2, 1), respostas(2, 1, 1, 1, 1)));
        aplicacao.registrar(sessao, resultado);

        assertThatThrownBy(() -> jdbc.update("UPDATE sessao SET presentes = 24 WHERE id = ?", sessao))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("UPDATE sessao SET presentes = NULL WHERE id = ?", sessao))
                .isInstanceOf(DataIntegrityViolationException.class);
        jdbc.update("UPDATE sessao SET presentes = 30 WHERE id = ?", sessao);

        assertThat(aplicacao.quiz(sessao).resultado()).contains(new ResultadoDoQuiz(30, resultado.questoes()));
    }

    /**
     * A projeção numera as questões pela posição, e o registro usa a mesma posição, mesmo que a ordem gravada
     * tenha um buraco.
     */
    @Test
    void registroUsaAMesmaNumeracaoDaProjecaoComBuracoNaOrdem() {
        VersaoNoBanco comBuraco = dados.cenarioAprovadoComQuiz(autora, curadora, 1, 2, 4);
        long outraSessao = inicio.iniciar(dados.turma(), comBuraco.cenarioId()).id();
        var resultado = new ResultadoDoQuiz(10, List.of(respostas(3, 7, 1, 1, 1)));

        assertThat(aplicacao.quiz(outraSessao).questoes())
                .extracting(QuestaoAprovada::numero, QuestaoAprovada::enunciado)
                .containsExactly(tuple(1, "Questão 1?"), tuple(2, "Questão 2?"), tuple(3, "Questão 4?"));
        aplicacao.registrar(outraSessao, resultado);

        assertThat(aplicacao.quiz(outraSessao).resultado()).contains(resultado);
        assertThat(jdbc.queryForList("""
                SELECT DISTINCT q.ordem::int FROM resultado_quiz r
                JOIN alternativa a ON a.id = r.alternativa_id JOIN questao q ON q.id = a.questao_id
                WHERE r.sessao_id = ?""", Integer.class, outraSessao)).containsExactly(4);
    }

    /** A contagem de papéis ou cartões pode terminar depois da aula. */
    @Test
    void sessaoEncerradaAindaRecebeORegistro() {
        controles.encerrar(sessao, ParticipacaoDaTurma.naoRegistrada());
        var resultado = new ResultadoDoQuiz(20, List.of(respostas(2, 5, 5, 5, 5)));

        aplicacao.registrar(sessao, resultado);

        assertThat(aplicacao.quiz(sessao).resultado()).contains(resultado);
    }

    // ---------------------------------------------------------------------------------------------
    // RF-31: o resultado vai às métricas pelo QuizRegistrado
    // ---------------------------------------------------------------------------------------------

    /**
     * (a) e (e) O registro publica o resultado gravado, com o acerto de cada questão contado pela alternativa
     * correta, e as métricas o guardam somado, mesmo com a sessão ainda aberta, antes do encerramento.
     */
    @Test
    void registroPublicaOResultadoEAsMetricasOGuardamAntesDoEncerramento() {
        aplicacao.registrar(sessao, new ResultadoDoQuiz(25, List.of(respostas(1, 18, 4, 2, 1), respostas(3, 10, 10, 0, 0))));

        assertThat(publicados()).singleElement().asString()
                .contains("\"presentes\":25,")
                .contains("{\"questao\":1,\"respostas\":25,\"acertos\":18}")
                .contains("{\"questao\":3,\"respostas\":20,\"acertos\":10}")
                .contains("\"tipo\":\"SIMULACAO\"")
                .doesNotContain("professor");
        assertThat(aguardarQuizNasMetricas(25))
                .containsEntry("presentes", 25)
                .containsEntry("questoes", 2)
                .containsEntry("respostas", 45)
                .containsEntry("acertos", 28);
        assertThat(jdbc.queryForObject("SELECT status FROM sessao WHERE id = ?", String.class, sessao))
                .isEqualTo("EM_ANDAMENTO");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM metrica_sessao WHERE sessao_id = ?", Integer.class, sessao))
                .as("sem encerramento, a sessão ainda não está nas métricas").isZero();
    }

    /**
     * (b) A correção que diminui os números substitui a linha inteira nas métricas, e não fica com o máximo; o
     * momento dela vem depois do registro anterior, mesmo feita logo em seguida.
     */
    @Test
    void correcaoQueDiminuiSubstituiOResultadoInteiro() {
        aplicacao.registrar(sessao, new ResultadoDoQuiz(25, List.of(respostas(1, 18, 4, 2, 1), respostas(2, 1, 1, 1, 1))));
        Instant primeiro = registradoEm();
        aplicacao.registrar(sessao, new ResultadoDoQuiz(24, List.of(respostas(1, 17, 4, 2, 1))));

        assertThat(registradoEm()).as("a correção vem depois").isAfter(primeiro);
        assertThat(publicados()).hasSize(2);
        assertThat(aguardarQuizNasMetricas(24))
                .containsEntry("presentes", 24)
                .containsEntry("questoes", 1)
                .containsEntry("respostas", 24)
                .containsEntry("acertos", 17);
    }

    /** (g) Desfeita a transação do registro, não fica nem o resultado nem a publicação. */
    @Test
    void registroDesfeitoNaoPublica() {
        transacao.executeWithoutResult(status -> {
            aplicacao.registrar(sessao, new ResultadoDoQuiz(20, List.of(respostas(2, 5, 5, 5, 5))));
            assertThat(publicados()).as("dentro da transação").hasSize(1);
            status.setRollbackOnly();
        });

        assertThat(publicados()).isEmpty();
        assertThat(aplicacao.quiz(sessao).resultado()).isEmpty();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM metrica_quiz WHERE sessao_id = ?", Integer.class, sessao))
                .isZero();
    }

    @Test
    void questaoQueNaoExisteNoQuizNaoGravaNada() {
        var resultado = new ResultadoDoQuiz(20, List.of(respostas(1, 5, 5, 5, 5), respostas(4, 1, 0, 0, 0)));

        assertThatThrownBy(() -> aplicacao.registrar(sessao, resultado))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("não existe a questão 4");
        assertThat(aplicacao.quiz(sessao).resultado()).isEmpty();
        assertThat(jdbc.queryForObject("SELECT presentes FROM sessao WHERE id = ?", Integer.class, sessao)).isNull();
    }

    /** RF-27: a versão aprovada sem quiz não muda (RN-08); o quiz só vem numa sessão com a versão nova. */
    @Test
    void versaoSemQuizNaoTemQuizParaAplicar() {
        VersaoNoBanco semQuiz = dados.cenarioAprovado(autora, curadora);
        long outraSessao = inicio.iniciar(dados.turma(), semQuiz.cenarioId()).id();

        assertThatThrownBy(() -> aplicacao.quiz(outraSessao)).isInstanceOf(QuizIndisponivel.class);
        assertThatThrownBy(() -> aplicacao.registrar(outraSessao, new ResultadoDoQuiz(10, List.of(respostas(1, 1, 0, 0, 0)))))
                .isInstanceOf(QuizIndisponivel.class);
    }

    /** RN-10: só o professor que conduz a sessão aplica o quiz dela. */
    @Test
    void outroProfessorNaoVeNemRegistraOQuiz() {
        logar(dados.usuario("PROFESSOR"), "ROLE_PROFESSOR");
        var resultado = new ResultadoDoQuiz(10, List.of(respostas(1, 1, 0, 0, 0)));

        assertThatThrownBy(() -> aplicacao.quiz(sessao)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> aplicacao.registrar(sessao, resultado)).isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void curadorSemPerfilDeProfessorNaoAplicaQuiz() {
        logar(professora, "ROLE_CURADOR");

        assertThatThrownBy(() -> aplicacao.quiz(sessao)).isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void sessaoInexistenteNaoTemQuiz() {
        assertThatThrownBy(() -> aplicacao.quiz(-1)).isInstanceOf(SessaoNaoEncontrada.class);
    }

    /** O banco só aceita alternativa do quiz da versão com que a sessão começou. */
    @Test
    void bancoRecusaAlternativaDeOutraVersao() {
        VersaoNoBanco outra = dados.cenarioAprovadoComQuiz(autora, curadora);
        long alternativaDeOutraVersao = jdbc.queryForObject("""
                SELECT a.id FROM alternativa a JOIN questao q ON q.id = a.questao_id
                WHERE q.cenario_versao_id = ? LIMIT 1""", Long.class, outra.versaoId());

        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO resultado_quiz (sessao_id, alternativa_id, quantidade, registrado_em)
                VALUES (?, ?, 1, now())""", sessao, alternativaDeOutraVersao))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("não é do quiz da versão da sessão");
    }

    @Test
    void bancoRecusaContagemNegativa() {
        long alternativa = jdbc.queryForObject("""
                SELECT a.id FROM alternativa a JOIN questao q ON q.id = a.questao_id
                JOIN sessao s ON s.cenario_versao_id = q.cenario_versao_id
                WHERE s.id = ? LIMIT 1""", Long.class, sessao);

        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO resultado_quiz (sessao_id, alternativa_id, quantidade, registrado_em)
                VALUES (?, ?, -1, now())""", sessao, alternativa))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    private List<Map<String, Object>> contagensNoBanco() {
        return jdbc.queryForList("""
                SELECT q.ordem::int AS questao, a.ordem::int AS alternativa, r.quantidade, a.correta
                FROM resultado_quiz r
                JOIN alternativa a ON a.id = r.alternativa_id
                JOIN questao q ON q.id = a.questao_id
                WHERE r.sessao_id = ?
                ORDER BY q.ordem, a.ordem""", sessao);
    }

    /** Os resultados do quiz publicados sobre esta sessão, como o registro de publicação os guarda. */
    private List<String> publicados() {
        return jdbc.queryForList("""
                SELECT serialized_event FROM event_publication WHERE event_type = ? AND serialized_event LIKE ?""",
                String.class, QuizRegistrado.class.getName(), "%\"sessaoId\":" + sessao + ",%");
    }

    private Instant registradoEm() {
        return jdbc.queryForObject(
                "SELECT max(registrado_em) FROM resultado_quiz WHERE sessao_id = ?", OffsetDateTime.class, sessao)
                .toInstant();
    }

    /** Espera as métricas terem o resultado com estes presentes e o devolve. */
    private Map<String, Object> aguardarQuizNasMetricas(int presentes) {
        String consulta = "SELECT presentes, questoes, respostas, acertos FROM metrica_quiz WHERE sessao_id = ?";
        await().atMost(Duration.ofSeconds(20)).until(() -> jdbc.queryForList(consulta, sessao).stream()
                .anyMatch(linha -> Integer.valueOf(presentes).equals(linha.get("presentes"))));
        return jdbc.queryForMap(consulta, sessao);
    }

    private static RespostasDaQuestao respostas(int questao, Integer... porAlternativa) {
        return new RespostasDaQuestao(questao, List.of(porAlternativa));
    }

    private static void logar(String email, String... perfis) {
        SecurityContextHolder.getContext().setAuthentication(new TestingAuthenticationToken(email, null, perfis));
    }
}
