package br.ufg.inf.labsimulacoes.cenarios;

import static br.ufg.inf.labsimulacoes.cenarios.Navegador.cod;
import static br.ufg.inf.labsimulacoes.cenarios.Navegador.local;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import br.ufg.inf.labsimulacoes.InfraestruturaDeTeste;
import br.ufg.inf.labsimulacoes.acesso.aplicacao.CadastroDeUsuarios;
import br.ufg.inf.labsimulacoes.acesso.dominio.Perfil;
import br.ufg.inf.labsimulacoes.cenarios.dominio.HabilidadeBncc;
import br.ufg.inf.labsimulacoes.cenarios.dominio.Habilidades;
import br.ufg.inf.labsimulacoes.ia.AdaptadorDeIa;
import br.ufg.inf.labsimulacoes.ia.FalhaNoProvedorDeIa;
import br.ufg.inf.labsimulacoes.ia.QuestaoSugerida;
import br.ufg.inf.labsimulacoes.ia.QuizSugerido;
import br.ufg.inf.labsimulacoes.ia.RoteiroSugerido;
import br.ufg.inf.labsimulacoes.ia.SugestaoDeCenario;
import br.ufg.inf.labsimulacoes.ia.SugestaoDeQuiz;
import java.io.IOException;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * Critérios de aceite da issue 46 pela tela, com requisições HTTP reais e o adaptador de IA simulado: o
 * autor pede o quiz do rascunho à IA (RF-27), o quiz entra no rascunho no formato do RN-26 e o curador vê
 * que ele foi sugerido pela IA (RN-04).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(InfraestruturaDeTeste.class)
class QuizSugeridoPelaTelaTest {

    private static final String SENHA = "uma senha de teste";
    private static final Pattern ID_NO_EDITOR = Pattern.compile("/cenarios/(\\d+)/editar");
    private static final AtomicInteger SEQUENCIA = new AtomicInteger();
    private static final String HABILIDADE = "EF08HI95";
    private static final String BOTAO = "Sugerir quiz com IA";
    private static final String AVISO_DO_QUIZ = "Quiz sugerido por IA";

    @LocalServerPort
    private int porta;

    @MockitoBean
    private AdaptadorDeIa adaptador;

    @Autowired
    private CadastroDeUsuarios cadastro;

    @Autowired
    private Habilidades habilidades;

    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void prepararCatalogoEIa() {
        habilidades.gravar(List.of(new HabilidadeBncc(
                HABILIDADE, "Identificar as grandes navegações.", "EF", List.of(8), "História")));
        when(adaptador.sugerirQuiz(any())).thenAnswer(chamada -> new SugestaoDeQuiz(questoes(4), metadados()));
    }

    /**
     * O botão envia o formulário do editor, que salva o rascunho antes do pedido. Um "Salvar" fora da tela vem
     * antes dele, para o Enter num campo salvar em vez de chamar a IA.
     */
    @Test
    void rascunhoSemQuizTemOBotaoDeSugerirOQuiz() throws Exception {
        var autora = logado(novoUsuario(Perfil.PROFESSOR));
        long id = rascunho(autora, semQuiz());

        String editor = autora.get("/cenarios/" + id + "/editar").body();

        assertThat(editor)
                .contains(BOTAO)
                .contains("name=\"acao\" value=\"sugerir-quiz\"")
                .doesNotContain("/quiz/sugestao")
                .doesNotContain(AVISO_DO_QUIZ);
        assertThat(editor.indexOf("name=\"acao\" value=\"salvar\""))
                .as("o Enter salva")
                .isNotNegative()
                .isLessThan(editor.indexOf("value=\"sugerir-quiz\""));
    }

    /** O cenário novo ainda não foi salvo, e o quiz é sugerido a partir do rascunho salvo. */
    @Test
    void cenarioNovoNaoTemOBotao() throws Exception {
        assertThat(logado(novoUsuario(Perfil.PROFESSOR)).get("/cenarios/novo").body()).doesNotContain(BOTAO);
    }

    /** Critério de aceite: o quiz gerado entra no rascunho, no formato do RN-26, marcado para a revisão. */
    @Test
    void quizSugeridoEntraNoRascunhoEOEditorMostraAMarca() throws Exception {
        var autora = logado(novoUsuario(Perfil.PROFESSOR));
        String formulario = semQuiz();
        long id = rascunho(autora, formulario);

        var resposta = pedirQuiz(autora, id, formulario);

        assertThat(local(resposta)).endsWith("/cenarios/" + id + "/editar");
        var editor = autora.get("/cenarios/" + id + "/editar").body();
        assertThat(editor)
                .contains("A IA sugeriu um quiz com 4 questões")
                .contains(AVISO_DO_QUIZ)
                .contains("4 questões</span>")
                .contains("name=\"quiz[3].alternativas[3]\"")
                .doesNotContain(BOTAO);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM questao q JOIN cenario_versao v ON v.id = q.cenario_versao_id
                WHERE v.cenario_id = ?""", Integer.class, id)).isEqualTo(4);
    }

    /** O pedido salva antes o que foi digitado, e a IA recebe o rascunho já com as alterações. */
    @Test
    void pedidoSalvaOFormularioAntesDeChamarAIa() throws Exception {
        var autora = logado(novoUsuario(Perfil.PROFESSOR));
        String titulo = titulo("Navegações");
        long id = rascunho(autora, semQuiz(titulo));

        pedirQuiz(autora, id, semQuiz(titulo).replace(cod("Lisboa, século XV"), cod("Sagres, século XV")));

        assertThat(autora.get("/cenarios/" + id + "/editar").body())
                .contains("Sagres, século XV")
                .contains("A IA sugeriu um quiz com 4 questões");
        verify(adaptador).sugerirQuiz(argThat(pedido -> "Sagres, século XV".equals(pedido.contexto())));
    }

    /** Um erro de validação volta ao editor sem gravar nada e sem chamar a IA. */
    @Test
    void pedidoComErroDeValidacaoNaoChamaAIa() throws Exception {
        var autora = logado(novoUsuario(Perfil.PROFESSOR));
        String formulario = semQuiz();
        long id = rascunho(autora, formulario);

        var resposta = pedirQuiz(autora, id, formulario.replace("duracaoPrevistaMin=15", "duracaoPrevistaMin=999"));

        assertThat(resposta.statusCode()).isEqualTo(200);
        assertThat(resposta.body()).contains("class=\"field-error\"");
        verify(adaptador, never()).sugerirQuiz(any());
    }

    /** RN-04: salvar o rascunho manda o quiz de volta sem a marca, e ela continua. */
    @Test
    void salvarORascunhoMantemAMarcaDoQuiz() throws Exception {
        var autora = logado(novoUsuario(Perfil.PROFESSOR));
        String titulo = titulo("Navegações");
        long id = rascunho(autora, semQuiz(titulo));
        pedirQuiz(autora, id, semQuiz(titulo));

        autora.postForm("/cenarios/" + id, semQuiz(titulo) + quizNoFormulario());

        assertThat(autora.get("/cenarios/" + id + "/editar").body()).contains(AVISO_DO_QUIZ);
    }

    /** Uma aba aberta antes da sugestão não tem o quiz: salvar por ela grava o texto e mantém o quiz e a marca. */
    @Test
    void salvarPorUmaAbaSemOQuizNaoApagaOQuizSugerido() throws Exception {
        var autora = logado(novoUsuario(Perfil.PROFESSOR));
        String titulo = titulo("Navegações");
        long id = rascunho(autora, semQuiz(titulo));
        pedirQuiz(autora, id, semQuiz(titulo));

        autora.postForm("/cenarios/" + id, semQuiz(titulo).replace(cod("Lisboa, século XV"), cod("Sagres, século XV")));

        assertThat(autora.get("/cenarios/" + id + "/editar").body())
                .contains("Sagres, século XV")
                .contains("4 questões</span>")
                .contains(AVISO_DO_QUIZ);
    }

    /** As questões em branco que o editor manda não contam como quiz: o botão continua depois de um erro. */
    @Test
    void erroDeValidacaoNoRascunhoSemQuizMantemOBotao() throws Exception {
        var autora = logado(novoUsuario(Perfil.PROFESSOR));
        String formulario = semQuiz();
        long id = rascunho(autora, formulario);
        String questoesEmBranco = IntStream.range(0, 3)
                .mapToObj(i -> QuizNoFormulario.questao(i, "", "", List.of("", "", "", ""), 0))
                .reduce("", String::concat);

        var resposta = autora.postForm("/cenarios/" + id,
                formulario.replace("duracaoPrevistaMin=15", "duracaoPrevistaMin=999") + questoesEmBranco);

        assertThat(resposta.statusCode()).isEqualTo(200);
        assertThat(resposta.body())
                .contains("class=\"field-error\"")
                .contains(BOTAO)
                .contains("0 questões</span>");
    }

    /** O editor abriu com o quiz gravado: apagar todas as questões e salvar tira o quiz do rascunho. */
    @Test
    void apagarAsQuestoesNoEditorRemoveOQuizGravado() throws Exception {
        var autora = logado(novoUsuario(Perfil.PROFESSOR));
        String formulario = semQuiz() + QuizNoFormulario.minimo(HABILIDADE);
        long id = rascunho(autora, formulario);
        assertThat(autora.get("/cenarios/" + id + "/editar").body()).contains("name=\"quizGravadoNaTela\" value=\"true\"");

        autora.postForm("/cenarios/" + id, semQuiz() + "&quizGravadoNaTela=true");

        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM questao q JOIN cenario_versao v ON v.id = q.cenario_versao_id
                WHERE v.cenario_id = ?""", Integer.class, id)).isZero();
        assertThat(autora.get("/cenarios/" + id + "/editar").body()).contains(BOTAO);
    }

    /** RN-04: o editor que volta com um erro de validação continua lembrando de conferir o quiz da IA. */
    @Test
    void erroAoSalvarMantemOAvisoDoQuiz() throws Exception {
        var autora = logado(novoUsuario(Perfil.PROFESSOR));
        String titulo = titulo("Navegações");
        long id = rascunho(autora, semQuiz(titulo));
        pedirQuiz(autora, id, semQuiz(titulo));

        var resposta = autora.postForm("/cenarios/" + id,
                semQuiz(titulo).replace("duracaoPrevistaMin=15", "duracaoPrevistaMin=999") + quizNoFormulario());

        assertThat(resposta.statusCode()).isEqualTo(200);
        assertThat(resposta.body()).contains("class=\"field-error\"").contains(AVISO_DO_QUIZ);
    }

    @Test
    void rascunhoComQuizNaoTemOBotaoEORecusaSemChamarAIa() throws Exception {
        var autora = logado(novoUsuario(Perfil.PROFESSOR));
        String formulario = semQuiz() + QuizNoFormulario.minimo(HABILIDADE);
        long id = rascunho(autora, formulario);

        assertThat(autora.get("/cenarios/" + id + "/editar").body()).doesNotContain(BOTAO).doesNotContain(AVISO_DO_QUIZ);
        pedirQuiz(autora, id, formulario);

        assertThat(autora.get("/cenarios/" + id + "/editar").body()).contains("O rascunho já tem um quiz");
        verify(adaptador, never()).sugerirQuiz(any());
    }

    @Test
    void falhaDaIaVoltaAoEditorComOAviso() throws Exception {
        when(adaptador.sugerirQuiz(any())).thenThrow(new FalhaNoProvedorDeIa("fora do ar", null));
        var autora = logado(novoUsuario(Perfil.PROFESSOR));
        String formulario = semQuiz();
        long id = rascunho(autora, formulario);

        pedirQuiz(autora, id, formulario);

        assertThat(autora.get("/cenarios/" + id + "/editar").body())
                .contains("A IA não conseguiu montar o quiz agora")
                .contains(BOTAO);
    }

    @Test
    void quizForaDoFormatoVoltaAoEditorComOAviso() throws Exception {
        when(adaptador.sugerirQuiz(any())).thenAnswer(chamada -> new SugestaoDeQuiz(questoes(2), metadados()));
        var autora = logado(novoUsuario(Perfil.PROFESSOR));
        String formulario = semQuiz();
        long id = rascunho(autora, formulario);

        pedirQuiz(autora, id, formulario);

        assertThat(autora.get("/cenarios/" + id + "/editar").body())
                .contains("A IA não montou questões suficientes no formato do quiz");
    }

    /** RN-13: o aviso diz o tipo do dado, sem repeti-lo. */
    @Test
    void rascunhoComDadoPessoalVoltaComOAvisoSemChamarAIa() throws Exception {
        var autora = logado(novoUsuario(Perfil.PROFESSOR));
        String formulario = semQuiz().replace(cod("Lisboa, século XV"), cod("Ligue (62) 98765-4321"));
        long id = rascunho(autora, formulario);

        pedirQuiz(autora, id, formulario);

        assertThat(autora.get("/cenarios/" + id + "/editar").body())
                .contains("O rascunho parece ter um dado pessoal");
        verify(adaptador, never()).sugerirQuiz(any());
    }

    /** Só o autor edita o rascunho, inclusive pedindo o quiz. */
    @Test
    void outroProfessorNaoPedeOQuiz() throws Exception {
        String formulario = semQuiz();
        long id = rascunho(logado(novoUsuario(Perfil.PROFESSOR)), formulario);

        var resposta = pedirQuiz(logado(novoUsuario(Perfil.PROFESSOR)), id, formulario);

        assertThat(resposta.statusCode()).isEqualTo(403);
        verify(adaptador, never()).sugerirQuiz(any());
    }

    /** RN-04: na revisão, o curador vê que o quiz de um cenário criado do zero foi sugerido pela IA. */
    @Test
    void curadorVeQueOQuizFoiSugeridoPelaIa() throws Exception {
        var autora = logado(novoUsuario(Perfil.PROFESSOR));
        String titulo = titulo("Navegações");
        long id = rascunho(autora, semQuiz(titulo));
        pedirQuiz(autora, id, semQuiz(titulo));
        assertThat(local(autora.postForm("/cenarios/" + id, semQuiz(titulo) + quizNoFormulario() + "&acao=enviar")))
                .endsWith("/cenarios/enviado");

        var revisao = logado(novoUsuario(Perfil.CURADOR)).get("/curadoria?cenario=" + id).body();

        assertThat(revisao)
                .contains(AVISO_DO_QUIZ)
                .contains("Confira as questões e as alternativas corretas com as fontes")
                .doesNotContain("Rascunho sugerido por IA");
    }

    /** RN-04: num cenário sugerido com o quiz (RF-07), o curador vê os dois avisos, o do roteiro e o do quiz. */
    @Test
    void curadorVeOAvisoDoQuizNoCenarioSugeridoPelaIa() throws Exception {
        when(adaptador.sugerirCenario(any())).thenAnswer(chamada -> new SugestaoDeCenario(new RoteiroSugerido(
                "Navegações", "Navegador português", "Conta a viagem", "Lisboa, século XV",
                List.of("Compreender as grandes navegações"), List.of("Não inventar fatos"),
                List.of("Livro didático da rede"), List.of(), "13 a 14 anos", 15), metadados()));
        var autora = logado(novoUsuario(Perfil.PROFESSOR));
        var sugerido = ID_NO_EDITOR.matcher(local(autora.postForm("/cenarios/sugestao",
                "tema=" + cod("As grandes navegações") + "&componente=" + cod("História") + "&ano=8&habilidades="
                        + HABILIDADE)));
        assertThat(sugerido.find()).as("rascunho sugerido").isTrue();
        long id = Long.parseLong(sugerido.group(1));
        autora.get("/cenarios/" + id + "/editar");
        assertThat(local(autora.postForm("/cenarios/" + id, semQuiz() + quizNoFormulario() + "&acao=enviar")))
                .endsWith("/cenarios/enviado");

        var revisao = logado(novoUsuario(Perfil.CURADOR)).get("/curadoria?cenario=" + id).body();

        assertThat(revisao)
                .contains("Rascunho sugerido por IA")
                .contains(AVISO_DO_QUIZ)
                .contains("Confira as questões e as alternativas corretas com as fontes");
    }

    // ---------------------------------------------------------------------------------------------
    // Apoio
    // ---------------------------------------------------------------------------------------------

    /** O botão "Sugerir quiz com IA" envia o formulário do editor, que salva o rascunho antes do pedido. */
    private static HttpResponse<String> pedirQuiz(Navegador autora, long id, String formulario)
            throws IOException, InterruptedException {
        return autora.postForm("/cenarios/" + id, formulario + "&acao=sugerir-quiz");
    }

    /** Segue o redirecionamento, como o navegador, para o aviso de "Rascunho salvo." não ficar para depois. */
    private long rascunho(Navegador autora, String formulario) throws IOException, InterruptedException {
        var id = ID_NO_EDITOR.matcher(local(autora.postForm("/cenarios", formulario)));
        assertThat(id.find()).as("rascunho salvo").isTrue();
        autora.get("/cenarios/" + id.group(1) + "/editar");
        return Long.parseLong(id.group(1));
    }

    private static String semQuiz() {
        return semQuiz(titulo("Navegações"));
    }

    private static String semQuiz(String titulo) {
        return "titulo=" + cod(titulo)
                + "&personagem=" + cod("Navegador português")
                + "&papelDaIa=" + cod("Conta a viagem em primeira pessoa")
                + "&contexto=" + cod("Lisboa, século XV")
                + "&objetivos=" + cod("Compreender as grandes navegações")
                + "&componente=" + cod("História")
                + "&ano=8"
                + "&habilidades=" + HABILIDADE
                + "&limitesDeAssunto=" + cod("Não inventar fatos")
                + "&fontes=" + cod("Livro didático da rede")
                + "&faixaEtaria=" + cod("13 a 14 anos")
                + "&duracaoPrevistaMin=15";
    }

    /** O quiz de {@link #questoes} como o editor o devolve a cada envio, em campos ocultos e sem a marca. */
    private static String quizNoFormulario() {
        return IntStream.range(0, 4)
                .mapToObj(i -> QuizNoFormulario.questao(i, enunciado(i + 1), HABILIDADE, alternativas(i + 1), 0))
                .reduce("", String::concat);
    }

    private static QuizSugerido questoes(int quantas) {
        return new QuizSugerido(IntStream.rangeClosed(1, quantas)
                .mapToObj(n -> new QuestaoSugerida(enunciado(n), HABILIDADE, alternativas(n), 0))
                .toList());
    }

    private static String enunciado(int n) {
        return "Questão " + n + " sobre as navegações?";
    }

    private static List<String> alternativas(int n) {
        return List.of("Certa " + n, "Errada A" + n, "Errada B" + n, "Errada C" + n);
    }

    /** O "AAA" põe o cenário no começo da fila, que é ordenada por título, mesmo com outros testes. */
    private static String titulo(String nome) {
        return "AAA " + nome + " " + SEQUENCIA.incrementAndGet();
    }

    private long metadados() {
        return jdbc.queryForObject(
                "INSERT INTO resposta_ia_meta (provedor, modelo, versao_prompt) VALUES ('openai', 'm', 'quiz-v1') RETURNING id",
                Long.class);
    }

    private String novoUsuario(Perfil... perfis) {
        String email = "quiz-ia-tela" + SEQUENCIA.incrementAndGet() + "@escola.test";
        cadastro.cadastrar("Pessoa de Teste", email, SENHA, Set.of(perfis));
        return email;
    }

    private Navegador logado(String email) throws IOException, InterruptedException {
        return Navegador.logado(porta, email, SENHA);
    }
}
