package br.ufg.inf.labsimulacoes.sessoes.aplicacao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import br.ufg.inf.labsimulacoes.InfraestruturaDeTeste;
import br.ufg.inf.labsimulacoes.cenarios.QuestaoAprovada;
import br.ufg.inf.labsimulacoes.eventos.QuizRegistrado;
import br.ufg.inf.labsimulacoes.metricas.aplicacao.ConsultaDasMetricas;
import br.ufg.inf.labsimulacoes.metricas.dominio.ComparacaoComAulaExpositiva;
import br.ufg.inf.labsimulacoes.metricas.dominio.FiltroDasMetricas;
import br.ufg.inf.labsimulacoes.metricas.dominio.Medicao;
import br.ufg.inf.labsimulacoes.sessoes.DadosDeSessao;
import br.ufg.inf.labsimulacoes.sessoes.DadosDeSessao.VersaoNoBanco;
import br.ufg.inf.labsimulacoes.sessoes.dominio.CenarioSemVersaoAprovada;
import br.ufg.inf.labsimulacoes.sessoes.dominio.NotaDeEngajamento;
import br.ufg.inf.labsimulacoes.sessoes.dominio.ParticipacaoDaTurma;
import br.ufg.inf.labsimulacoes.sessoes.dominio.RegistroDoEncerramento;
import br.ufg.inf.labsimulacoes.sessoes.dominio.RespostasDaQuestao;
import br.ufg.inf.labsimulacoes.sessoes.dominio.ResultadoDoQuiz;
import br.ufg.inf.labsimulacoes.sessoes.dominio.Sessao;
import br.ufg.inf.labsimulacoes.sessoes.dominio.SessaoSemConversa;
import br.ufg.inf.labsimulacoes.sessoes.dominio.StatusDaSessao;
import br.ufg.inf.labsimulacoes.sessoes.dominio.TipoDaSessao;
import br.ufg.inf.labsimulacoes.sessoes.dominio.TurmaComSessaoEmAndamento;
import br.ufg.inf.labsimulacoes.sessoes.dominio.TurmaNaoEncontrada;
import br.ufg.inf.labsimulacoes.sessoes.dominio.VersaoSemQuiz;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * Sessão de controle pelos casos de uso, com PostgreSQL e Redis reais (RF-30): a aula expositiva começa, aplica
 * o mesmo quiz da simulação e é encerrada com a participação da turma, sem conversa com o personagem. Depois, a
 * comparação com a simulação aparece pela API do módulo (RN-30).
 *
 * <p>Usa o mesmo contexto da aplicação do quiz, porque também confirma versões aprovadas com quiz, que não podem
 * ser apagadas (RN-08). Cada teste usa turmas, usuários e cenários novos.
 */
@SpringBootTest(properties = "lab.teste.contexto=aplicacao-do-quiz")
@Import(InfraestruturaDeTeste.class)
class SessaoDeControleEmSalaTest {

    @Autowired
    private InicioDeSessao inicio;

    @Autowired
    private ControlesDaSessao controles;

    @Autowired
    private AplicacaoDoQuiz aplicacao;

    @Autowired
    private ConversaDaSessao conversa;

    @Autowired
    private ConsultaDasMetricas metricas;

    @Autowired
    private JdbcTemplate jdbc;

    private DadosDeSessao dados;
    private long autora;
    private long curadora;
    private long turma;
    private VersaoNoBanco cenario;

    @BeforeEach
    void prepararProfessoraTurmaECenarioComQuiz() {
        dados = new DadosDeSessao(jdbc);
        autora = dados.idDe(dados.usuario("PROFESSOR"));
        curadora = dados.idDe(dados.usuario("CURADOR"));
        turma = dados.turma();
        cenario = dados.cenarioAprovadoComQuiz(autora, curadora);
        logar(dados.usuario("PROFESSOR"), "ROLE_PROFESSOR");
    }

    @AfterEach
    void sair() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void professoraIniciaSessaoDeControleComAVersaoVigente() {
        Sessao sessao = inicio.iniciarControle(turma, cenario.cenarioId());

        assertThat(sessao.tipo()).isEqualTo(TipoDaSessao.CONTROLE);
        assertThat(sessao.versaoId()).isEqualTo(cenario.versaoId());
        assertThat(sessao.status()).isEqualTo(StatusDaSessao.EM_ANDAMENTO);
        assertThat(jdbc.queryForObject("SELECT tipo FROM sessao WHERE id = ?", String.class, sessao.id()))
                .isEqualTo("CONTROLE");
        assertThat(controles.estado(sessao.id()).status()).isEqualTo(StatusDaSessao.EM_ANDAMENTO);
    }

    /** RN-30: sem quiz, a sessão de controle não teria o que comparar. Nada é gravado. */
    @Test
    void cenarioSemQuizNaoIniciaSessaoDeControle() {
        VersaoNoBanco semQuiz = dados.cenarioAprovado(autora, curadora);

        assertThatThrownBy(() -> inicio.iniciarControle(turma, semQuiz.cenarioId())).isInstanceOf(VersaoSemQuiz.class);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM sessao WHERE turma_id = ?", Integer.class, turma))
                .isZero();
    }

    @Test
    void turmaInexistenteOuCenarioNaoAprovadoSaoRecusados() {
        long rascunho = dados.cenarioEmRascunho(autora);

        assertThatThrownBy(() -> inicio.iniciarControle(-1, cenario.cenarioId())).isInstanceOf(TurmaNaoEncontrada.class);
        assertThatThrownBy(() -> inicio.iniciarControle(turma, rascunho)).isInstanceOf(CenarioSemVersaoAprovada.class);
    }

    /** RN-10: a turma tem no máximo uma sessão em andamento, de qualquer tipo. */
    @Test
    void turmaComSessaoEmAndamentoNaoIniciaOutraDeNenhumTipo() {
        inicio.iniciar(turma, cenario.cenarioId());
        assertThatThrownBy(() -> inicio.iniciarControle(turma, cenario.cenarioId()))
                .isInstanceOf(TurmaComSessaoEmAndamento.class);

        long outraTurma = dados.turma();
        inicio.iniciarControle(outraTurma, cenario.cenarioId());
        assertThatThrownBy(() -> inicio.iniciar(outraTurma, cenario.cenarioId()))
                .isInstanceOf(TurmaComSessaoEmAndamento.class);
    }

    /** A recusa vem antes do filtro de dados pessoais e da moderação: nada chega ao provedor nem é gravado. */
    @Test
    void sessaoDeControleNaoRecebePergunta() {
        long sessao = inicio.iniciarControle(turma, cenario.cenarioId()).id();

        assertThatThrownBy(() -> conversa.enviarPergunta(sessao, "Quem inventou o avião?"))
                .isInstanceOf(SessaoSemConversa.class);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM mensagem WHERE sessao_id = ?", Integer.class, sessao))
                .isZero();
    }

    /** RF-30: o mesmo quiz da versão, aplicado e registrado como na simulação (RF-28, RN-27). */
    @Test
    void sessaoDeControleAplicaOMesmoQuizDaVersao() {
        long simulacao = inicio.iniciar(dados.turma(), cenario.cenarioId()).id();
        long controle = inicio.iniciarControle(turma, cenario.cenarioId()).id();
        var resultado = new ResultadoDoQuiz(28, List.of(respostas(1, 12, 8, 5, 3), respostas(2, 20, 4, 2, 2)));

        QuizDaSessao quiz = aplicacao.quiz(controle);
        aplicacao.registrar(controle, resultado);

        assertThat(quiz.questoes()).extracting(QuestaoAprovada::numero).containsExactly(1, 2, 3);
        assertThat(quiz.questoes()).isEqualTo(aplicacao.quiz(simulacao).questoes());
        assertThat(aplicacao.quiz(controle).resultado()).contains(resultado);
    }

    /**
     * (f) RF-31: o quiz da aula expositiva vai às métricas como o da simulação, com o tipo da sessão no evento. Nas
     * métricas, o tipo fica com a sessão encerrada, em metrica_sessao, e o resultado em metrica_quiz.
     */
    @Test
    void quizDaSessaoDeControleVaiAsMetricasComOTipo() {
        long controle = inicio.iniciarControle(turma, cenario.cenarioId()).id();

        aplicacao.registrar(controle, new ResultadoDoQuiz(28, List.of(respostas(1, 12, 8, 5, 3), respostas(2, 20, 4, 2, 2))));
        controles.encerrar(controle, ParticipacaoDaTurma.registrada(new NotaDeEngajamento(4)));

        assertThat(jdbc.queryForObject("""
                SELECT serialized_event FROM event_publication WHERE event_type = ? AND serialized_event LIKE ?""",
                String.class, QuizRegistrado.class.getName(), "%\"sessaoId\":" + controle + ",%"))
                .contains("\"tipo\":\"CONTROLE\"");
        await().atMost(Duration.ofSeconds(20)).until(() -> jdbc.queryForObject("""
                SELECT count(*) FROM metrica_quiz q JOIN metrica_sessao s ON s.sessao_id = q.sessao_id
                WHERE q.sessao_id = ?""", Integer.class, controle) == 1);
        assertThat(jdbc.queryForMap("""
                SELECT s.tipo, q.presentes, q.questoes, q.respostas, q.acertos
                FROM metrica_quiz q JOIN metrica_sessao s ON s.sessao_id = q.sessao_id WHERE q.sessao_id = ?""",
                controle))
                .containsEntry("tipo", "CONTROLE")
                .containsEntry("presentes", 28)
                .containsEntry("questoes", 2)
                .containsEntry("respostas", 56)
                .containsEntry("acertos", 32);
    }

    /** RF-29: encerra com a participação da turma, como a simulação, e sem perguntas nem respostas. */
    @Test
    void sessaoDeControleEncerraComAParticipacaoDaTurma() {
        long sessao = inicio.iniciarControle(turma, cenario.cenarioId()).id();

        controles.encerrar(sessao, ParticipacaoDaTurma.registrada(new NotaDeEngajamento(4)));

        RegistroDoEncerramento registro = controles.registroDoEncerramento(sessao).orElseThrow();
        assertThat(registro.nota()).isEqualTo(new NotaDeEngajamento(4));
        assertThat(registro.perguntasDaTurma()).isZero();
        assertThat(registro.respostasDaIa()).isZero();
        assertThat(controles.sessao(sessao).status()).isEqualTo(StatusDaSessao.ENCERRADA);
    }

    /**
     * RN-30, de ponta a ponta: uma simulação e uma aula expositiva encerradas com a nota e o quiz registrados, na
     * mesma série e com o mesmo quiz, chegam às métricas pelos eventos, e a consulta de Métricas mostra a comparação.
     * O banco é compartilhado com outros testes, então a consulta é filtrada pela versão deste teste.
     */
    @Test
    void comparacaoApareceNasMetricasComUmaSessaoDeCadaTipoEOMesmoQuiz() {
        long simulacao = sessaoEncerradaComQuiz(inicio.iniciar(dados.turma(), cenario.cenarioId()).id());
        long controle = sessaoEncerradaComQuiz(inicio.iniciarControle(turma, cenario.cenarioId()).id());
        aguardarNasMetricas(List.of(simulacao, controle), List.of(simulacao, controle));

        assertThat(comparacoesDaVersao()).singleElement().satisfies(comparacao -> {
            assertThat(comparacao.anoSerie()).isEqualTo("8º ano");
            assertThat(comparacao.simulacao().sessoes()).isEqualTo(1);
            assertThat(comparacao.controle().sessoes()).isEqualTo(1);
            assertThat(comparacao.simulacao().quiz().taxaDeAcerto().valor()).contains(new BigDecimal("0.5000"));
            assertThat(comparacao.controle().quiz().taxaDeAcerto().valor()).contains(new BigDecimal("0.5000"));
        });
        // Na visão da professora, com uma sessão de cada lado, o grupo aparece sem nenhum número (RF-31).
        assertThat(metricas.comparacoes(daVersao())).singleElement().satisfies(comparacao -> {
            assertThat(comparacao.anoSerie()).isEqualTo("8º ano");
            assertThat(comparacao.comparacao()).isEqualTo(new Medicao.Insuficiente<>(3));
        });
    }

    /** RN-30: sem a aula expositiva, ou com ela sem o quiz registrado, a comparação não aparece nas métricas. */
    @Test
    void comparacaoNaoApareceNasMetricasSemAulaExpositivaComOQuizRegistrado() {
        long simulacao = sessaoEncerradaComQuiz(inicio.iniciar(dados.turma(), cenario.cenarioId()).id());
        aguardarNasMetricas(List.of(simulacao), List.of(simulacao));
        assertThat(comparacoesDaVersao()).isEmpty();

        long controleSemQuiz = inicio.iniciarControle(turma, cenario.cenarioId()).id();
        controles.encerrar(controleSemQuiz, ParticipacaoDaTurma.registrada(new NotaDeEngajamento(3)));
        aguardarNasMetricas(List.of(simulacao, controleSemQuiz), List.of(simulacao));
        assertThat(comparacoesDaVersao()).isEmpty();
    }

    @Test
    void curadorSemPerfilDeProfessorNaoIniciaSessaoDeControle() {
        logar(dados.usuario("CURADOR"), "ROLE_CURADOR");

        assertThatThrownBy(() -> inicio.iniciarControle(turma, cenario.cenarioId()))
                .isInstanceOf(AccessDeniedException.class);
    }

    /** Registra o quiz e encerra com a participação da turma, como a professora faz no fim da aula. */
    private long sessaoEncerradaComQuiz(long sessao) {
        aplicacao.registrar(sessao, new ResultadoDoQuiz(20, List.of(respostas(1, 10, 5, 3, 2))));
        controles.encerrar(sessao, ParticipacaoDaTurma.registrada(new NotaDeEngajamento(4)));
        return sessao;
    }

    /**
     * As comparações das métricas, só da versão do cenário deste teste, na visão completa do curador, que mostra a
     * comparação já com uma sessão de cada lado (RN-30). A professora logada volta no fim.
     */
    private List<ComparacaoComAulaExpositiva> comparacoesDaVersao() {
        var professora = SecurityContextHolder.getContext().getAuthentication();
        logar("curadora@escola.test", "ROLE_CURADOR");
        try {
            return metricas.comparacoes(daVersao()).stream()
                    .map(comparacao -> comparacao.comparacao().disponivel())
                    .toList();
        } finally {
            SecurityContextHolder.getContext().setAuthentication(professora);
        }
    }

    private FiltroDasMetricas daVersao() {
        return new FiltroDasMetricas(null, cenario.versaoId(), null, null, null);
    }

    /** Os ouvintes de Métricas gravaram as sessões encerradas e os quizzes dados. */
    private void aguardarNasMetricas(List<Long> sessoes, List<Long> comQuiz) {
        await().atMost(Duration.ofSeconds(20)).until(() -> contarNasMetricas("metrica_sessao", sessoes) == sessoes.size()
                && contarNasMetricas("metrica_quiz", comQuiz) == comQuiz.size());
    }

    private int contarNasMetricas(String tabela, List<Long> sessoes) {
        return jdbc.queryForObject("SELECT count(*) FROM " + tabela + " WHERE sessao_id = ANY (?)", Integer.class,
                (Object) sessoes.toArray(Long[]::new));
    }

    private static RespostasDaQuestao respostas(int questao, Integer... porAlternativa) {
        return new RespostasDaQuestao(questao, List.of(porAlternativa));
    }

    private static void logar(String email, String... perfis) {
        SecurityContextHolder.getContext().setAuthentication(new TestingAuthenticationToken(email, null, perfis));
    }
}
