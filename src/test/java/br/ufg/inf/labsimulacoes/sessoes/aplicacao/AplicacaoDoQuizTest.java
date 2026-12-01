package br.ufg.inf.labsimulacoes.sessoes.aplicacao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import br.ufg.inf.labsimulacoes.InfraestruturaDeTeste;
import br.ufg.inf.labsimulacoes.cenarios.QuestaoAprovada;
import br.ufg.inf.labsimulacoes.sessoes.DadosDeSessao;
import br.ufg.inf.labsimulacoes.sessoes.DadosDeSessao.VersaoNoBanco;
import br.ufg.inf.labsimulacoes.sessoes.dominio.ParticipacaoDaTurma;
import br.ufg.inf.labsimulacoes.sessoes.dominio.QuizIndisponivel;
import br.ufg.inf.labsimulacoes.sessoes.dominio.RespostasDaQuestao;
import br.ufg.inf.labsimulacoes.sessoes.dominio.ResultadoDoQuiz;
import br.ufg.inf.labsimulacoes.sessoes.dominio.SessaoNaoEncontrada;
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

    private static RespostasDaQuestao respostas(int questao, Integer... porAlternativa) {
        return new RespostasDaQuestao(questao, List.of(porAlternativa));
    }

    private static void logar(String email, String... perfis) {
        SecurityContextHolder.getContext().setAuthentication(new TestingAuthenticationToken(email, null, perfis));
    }
}
