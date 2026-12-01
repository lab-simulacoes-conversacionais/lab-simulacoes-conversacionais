package br.ufg.inf.labsimulacoes.cenarios.aplicacao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import br.ufg.inf.labsimulacoes.InfraestruturaDeTeste;
import br.ufg.inf.labsimulacoes.cenarios.dominio.Cenario;
import br.ufg.inf.labsimulacoes.cenarios.dominio.CenarioForaDeRascunho;
import br.ufg.inf.labsimulacoes.cenarios.dominio.CenarioNaoEncontrado;
import br.ufg.inf.labsimulacoes.cenarios.dominio.Cenarios;
import br.ufg.inf.labsimulacoes.cenarios.dominio.ConteudoDoCenario;
import br.ufg.inf.labsimulacoes.cenarios.dominio.ConteudosDeTeste;
import br.ufg.inf.labsimulacoes.cenarios.dominio.ExigenciaDoQuiz;
import br.ufg.inf.labsimulacoes.cenarios.dominio.HabilidadeBncc;
import br.ufg.inf.labsimulacoes.cenarios.dominio.Habilidades;
import br.ufg.inf.labsimulacoes.cenarios.dominio.LimiteDeSugestoesAtingido;
import br.ufg.inf.labsimulacoes.cenarios.dominio.QuestaoDoQuiz;
import br.ufg.inf.labsimulacoes.cenarios.dominio.QuizDoCenario;
import br.ufg.inf.labsimulacoes.cenarios.dominio.QuizSugeridoInvalido;
import br.ufg.inf.labsimulacoes.cenarios.dominio.RoteiroDoCenario;
import br.ufg.inf.labsimulacoes.cenarios.dominio.SugestaoDeQuizNaoPermitida;
import br.ufg.inf.labsimulacoes.ia.AdaptadorDeIa;
import br.ufg.inf.labsimulacoes.ia.FalhaNoProvedorDeIa;
import br.ufg.inf.labsimulacoes.ia.PedidoDeQuiz;
import br.ufg.inf.labsimulacoes.ia.QuestaoSugerida;
import br.ufg.inf.labsimulacoes.ia.QuizSugerido;
import br.ufg.inf.labsimulacoes.ia.SugestaoDeQuiz;
import br.ufg.inf.labsimulacoes.ia.TextoComDadoPessoal;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;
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
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;

/**
 * Sugestão do quiz de um rascunho pela IA (RF-27), com perfis e PostgreSQL reais e o adaptador de IA
 * simulado. Cada teste desfaz o que gravou.
 */
@SpringBootTest
@Import(InfraestruturaDeTeste.class)
@Transactional
class SugestaoDeQuizzesTest {

    private static final String PROFESSORA = "professora-quiz-ia@escola.test";
    private static final String OUTRA_PROFESSORA = "outra-professora-quiz-ia@escola.test";

    @MockitoBean
    private AdaptadorDeIa adaptador;

    @Autowired
    private SugestaoDeQuizzes sugestao;

    @Autowired
    private AutoriaDeCenarios autoria;

    @Autowired
    private Cenarios cenarios;

    @Autowired
    private Habilidades habilidades;

    @Autowired
    private JdbcTemplate jdbc;

    private long professora;
    private long geracao;

    @BeforeEach
    void prepararUsuariosCatalogoEGeracao() {
        professora = inserirUsuario(PROFESSORA);
        inserirUsuario(OUTRA_PROFESSORA);
        habilidades.gravar(List.of(new HabilidadeBncc("EF08HI03", "Descrição", "EF", List.of(8), "História")));
        geracao = jdbc.queryForObject("""
                INSERT INTO resposta_ia_meta (provedor, modelo, versao_prompt)
                VALUES ('openai', 'modelo', 'quiz-v1') RETURNING id""", Long.class);
        when(adaptador.sugerirQuiz(any())).thenReturn(new SugestaoDeQuiz(new QuizSugerido(questoes(5)), geracao));
    }

    @AfterEach
    void sair() {
        SecurityContextHolder.clearContext();
    }

    /** Critério de aceite da issue: o quiz gerado entra no rascunho no formato do RN-26, para o curador revisar. */
    @Test
    void quizSugeridoEntraNoRascunhoNoFormatoDoRn26EMarcado() {
        long id = rascunhoSemQuiz();
        logar(PROFESSORA, "ROLE_PROFESSOR");

        Cenario comQuiz = sugestao.sugerir(id);

        QuizDoCenario quiz = autoria.buscar(id).versao().conteudo().quiz();
        assertThat(quiz).isEqualTo(comQuiz.versao().conteudo().quiz());
        assertThat(quiz.questoes()).hasSize(5).allSatisfy(questao -> {
            assertThat(questao.alternativas()).hasSize(QuestaoDoQuiz.NUMERO_DE_ALTERNATIVAS);
            assertThat(questao.habilidade()).isEqualTo("EF08HI03");
        });
        assertThat(quiz.sugeridoPorIa()).isTrue();
        assertThat(quiz.sugestaoDaIa()).isEqualTo(geracao);
        // RN-26: com o quiz, o rascunho fica pronto para a curadoria, que o revisa com o cenário.
        assertThat(comQuiz.versao().conteudo().pendencias()).isEmpty();
    }

    @Test
    void adaptadorRecebeORascunhoComObjetivosEHabilidades() {
        long id = rascunhoSemQuiz();
        logar(PROFESSORA, "ROLE_PROFESSOR");

        sugestao.sugerir(id);

        var roteiro = ConteudosDeTeste.ROTEIRO;
        verify(adaptador).sugerirQuiz(new PedidoDeQuiz("O voo do 14-bis", roteiro.personagem(), roteiro.contexto(),
                "História", 8, roteiro.objetivos(), List.of("EF08HI03"), roteiro.fontes()));
    }

    /** RN-26: o que a IA erra fica de fora; o resto entra. */
    @Test
    void questoesForaDoFormatoFicamDeFora() {
        List<QuestaoSugerida> comErros = new ArrayList<>(questoes(3));
        comErros.add(new QuestaoSugerida("Três alternativas?", "EF08HI03", List.of("a", "b", "c"), 0));
        comErros.add(new QuestaoSugerida("Outra habilidade?", "EF08GE01", List.of("a", "b", "c", "d"), 0));
        when(adaptador.sugerirQuiz(any())).thenReturn(new SugestaoDeQuiz(new QuizSugerido(comErros), geracao));
        long id = rascunhoSemQuiz();
        logar(PROFESSORA, "ROLE_PROFESSOR");

        assertThat(sugestao.sugerir(id).versao().conteudo().quiz().questoes()).hasSize(3);
    }

    @Test
    void quizComMenosDeTresQuestoesValidasNaoGravaNada() {
        when(adaptador.sugerirQuiz(any())).thenReturn(new SugestaoDeQuiz(new QuizSugerido(questoes(2)), geracao));
        long id = rascunhoSemQuiz();
        logar(PROFESSORA, "ROLE_PROFESSOR");

        assertThatThrownBy(() -> sugestao.sugerir(id)).isInstanceOf(QuizSugeridoInvalido.class);
        assertThat(autoria.buscar(id).versao().conteudo().quiz().temQuestoes()).isFalse();
    }

    /** RN-04: o autor ajusta o rascunho, e o quiz continua marcado para o curador. */
    @Test
    void autorSalvaORascunhoSemPerderAMarcaDoQuiz() {
        long id = rascunhoSemQuiz();
        logar(PROFESSORA, "ROLE_PROFESSOR");
        QuizDoCenario sugerido = sugestao.sugerir(id).versao().conteudo().quiz();

        autoria.alterarRascunho(id, ConteudosDeTeste.completo().comQuiz(new QuizDoCenario(sugerido.questoes())));

        assertThat(autoria.buscar(id).versao().conteudo().quiz().sugestaoDaIa()).isEqualTo(geracao);
    }

    @Test
    void rascunhoComQuizERecusadoSemChamarAIa() {
        long id = cenarios.salvar(Cenario.novo(professora, ConteudosDeTeste.completo())).id();
        logar(PROFESSORA, "ROLE_PROFESSOR");

        assertThatThrownBy(() -> sugestao.sugerir(id))
                .isInstanceOf(SugestaoDeQuizNaoPermitida.class)
                .hasMessageContaining("já tem um quiz");
        verify(adaptador, never()).sugerirQuiz(any());
    }

    @Test
    void rascunhoSemHabilidadeERecusadoSemChamarAIa() {
        long id = cenarios.salvar(Cenario.novo(professora, ConteudosDeTeste.soComTitulo())).id();
        logar(PROFESSORA, "ROLE_PROFESSOR");

        assertThatThrownBy(() -> sugestao.sugerir(id)).isInstanceOf(SugestaoDeQuizNaoPermitida.class);
        verify(adaptador, never()).sugerirQuiz(any());
    }

    /** RN-04: a IA nunca mexe numa versão que saiu do rascunho. */
    @Test
    void cenarioEmCuradoriaERecusadoSemChamarAIa() {
        var semQuiz = ConteudosDeTeste.completo().comQuiz(QuizDoCenario.vazio());
        long id = cenarios.salvar(cenarios.salvar(Cenario.novo(professora, semQuiz))
                        .enviarACuradoria(professora, ExigenciaDoQuiz.DESLIGADA))
                .id();
        logar(PROFESSORA, "ROLE_PROFESSOR");

        assertThatThrownBy(() -> sugestao.sugerir(id)).isInstanceOf(CenarioForaDeRascunho.class);
        verify(adaptador, never()).sugerirQuiz(any());
    }

    @Test
    void soOAutorPedeOQuiz() {
        long id = rascunhoSemQuiz();
        logar(OUTRA_PROFESSORA, "ROLE_PROFESSOR");

        assertThatThrownBy(() -> sugestao.sugerir(id)).isInstanceOf(AccessDeniedException.class);
        verify(adaptador, never()).sugerirQuiz(any());
    }

    @Test
    void cenarioInexistenteERecusado() {
        logar(PROFESSORA, "ROLE_PROFESSOR");

        assertThatThrownBy(() -> sugestao.sugerir(-1)).isInstanceOf(CenarioNaoEncontrado.class);
    }

    /** RN-13: o rascunho com dado pessoal não vai à IA nem conta no limite. */
    @Test
    void rascunhoComDadoPessoalERecusadoSemChamarAIa() {
        var roteiro = ConteudosDeTeste.ROTEIRO;
        var comEmail = new RoteiroDoCenario(roteiro.personagem(),
                roteiro.papelDaIa(), "Escreva para fulano@exemplo.com", roteiro.objetivos(),
                roteiro.limitesDeAssunto(), roteiro.fontes(), roteiro.perguntasDisparadoras());
        long id = cenarios.salvar(Cenario.novo(professora, new ConteudoDoCenario(
                "O voo do 14-bis", comEmail, ConteudosDeTeste.CURRICULO, "13 a 14 anos", 20))).id();
        logar(PROFESSORA, "ROLE_PROFESSOR");

        assertThatThrownBy(() -> sugestao.sugerir(id)).isInstanceOf(TextoComDadoPessoal.class);
        verify(adaptador, never()).sugerirQuiz(any());
    }

    /** RN-13: as fontes não passam pelo bloqueio, e um ISBN de 10 dígitos não é tomado por telefone. */
    @Test
    void fontesComIsbnNaoBloqueiamOPedido() {
        var roteiro = ConteudosDeTeste.ROTEIRO;
        var comIsbn = new RoteiroDoCenario(roteiro.personagem(), roteiro.papelDaIa(), roteiro.contexto(),
                roteiro.objetivos(), roteiro.limitesDeAssunto(), List.of("Livro sobre o 14-bis, ISBN 8535902775"),
                roteiro.perguntasDisparadoras());
        long id = cenarios.salvar(Cenario.novo(professora, new ConteudoDoCenario(
                "O voo do 14-bis", comIsbn, ConteudosDeTeste.CURRICULO, "13 a 14 anos", 20))).id();
        logar(PROFESSORA, "ROLE_PROFESSOR");

        assertThat(sugestao.sugerir(id).versao().conteudo().quiz().temQuestoes()).isTrue();
        verify(adaptador).sugerirQuiz(any());
    }

    /** RNF-13: o quiz conta no mesmo limite da sugestão de cenário. */
    @Test
    void pedidoAlemDoLimiteERecusadoSemChamarAIa() {
        List<Long> rascunhos = IntStream.range(0, 11).mapToObj(i -> rascunhoSemQuiz()).toList();
        logar(PROFESSORA, "ROLE_PROFESSOR");
        rascunhos.subList(0, 10).forEach(sugestao::sugerir);

        assertThatThrownBy(() -> sugestao.sugerir(rascunhos.getLast())).isInstanceOf(LimiteDeSugestoesAtingido.class);
        verify(adaptador, times(10)).sugerirQuiz(any());
    }

    @Test
    void falhaDoProvedorNaoGravaNada() {
        when(adaptador.sugerirQuiz(any())).thenThrow(new FalhaNoProvedorDeIa("fora do ar", null));
        long id = rascunhoSemQuiz();
        logar(PROFESSORA, "ROLE_PROFESSOR");

        assertThatThrownBy(() -> sugestao.sugerir(id)).isInstanceOf(FalhaNoProvedorDeIa.class);
        assertThat(autoria.buscar(id).versao().conteudo().quiz().temQuestoes()).isFalse();
    }

    /** O rascunho pode mudar enquanto a IA gera: se o autor escreveu um quiz nesse meio-tempo, ele fica. */
    @Test
    void quizEscritoDuranteAGeracaoNaoESubstituido() {
        long id = rascunhoSemQuiz();
        when(adaptador.sugerirQuiz(any())).thenAnswer(chamada -> {
            cenarios.salvar(cenarios.buscar(id).orElseThrow().alterarRascunho(ConteudosDeTeste.completo()));
            return new SugestaoDeQuiz(new QuizSugerido(questoes(5)), geracao);
        });
        logar(PROFESSORA, "ROLE_PROFESSOR");

        assertThatThrownBy(() -> sugestao.sugerir(id)).isInstanceOf(SugestaoDeQuizNaoPermitida.class);
        assertThat(autoria.buscar(id).versao().conteudo().quiz()).isEqualTo(ConteudosDeTeste.QUIZ);
    }

    /** RN-37: o administrador não usa conteúdo pedagógico. */
    @Test
    void administradorNaoPedeQuiz() {
        long id = rascunhoSemQuiz();
        logar(PROFESSORA, "ROLE_ADMINISTRADOR");

        assertThatThrownBy(() -> sugestao.sugerir(id)).isInstanceOf(AccessDeniedException.class);
        verify(adaptador, never()).sugerirQuiz(any());
    }

    private long rascunhoSemQuiz() {
        var conteudo = ConteudosDeTeste.completo().comQuiz(QuizDoCenario.vazio());
        return cenarios.salvar(Cenario.novo(professora, conteudo)).id();
    }

    private static List<QuestaoSugerida> questoes(int quantas) {
        return IntStream.rangeClosed(1, quantas)
                .mapToObj(n -> new QuestaoSugerida("O que o 14-bis fez de novo, item " + n + "?", "EF08HI03",
                        List.of("Decolou sozinho " + n, "Usou hélio " + n, "Foi lançado " + n, "Não voou " + n),
                        n % QuestaoDoQuiz.NUMERO_DE_ALTERNATIVAS))
                .toList();
    }

    private long inserirUsuario(String email) {
        return jdbc.queryForObject(
                "INSERT INTO usuario (nome, email, senha_hash) VALUES ('Usuária', ?, 'hash') RETURNING id",
                Long.class,
                email);
    }

    private static void logar(String email, String... papeis) {
        SecurityContextHolder.getContext().setAuthentication(new TestingAuthenticationToken(email, null, papeis));
    }
}
