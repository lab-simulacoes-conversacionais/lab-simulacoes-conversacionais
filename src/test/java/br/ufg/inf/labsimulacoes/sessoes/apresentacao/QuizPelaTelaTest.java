package br.ufg.inf.labsimulacoes.sessoes.apresentacao;

import static org.assertj.core.api.Assertions.assertThat;

import br.ufg.inf.labsimulacoes.InfraestruturaDeTeste;
import br.ufg.inf.labsimulacoes.acesso.aplicacao.CadastroDeUsuarios;
import br.ufg.inf.labsimulacoes.acesso.dominio.Perfil;
import br.ufg.inf.labsimulacoes.ia.AdaptadorDeIa;
import br.ufg.inf.labsimulacoes.sessoes.DadosDeSessao;
import java.net.http.HttpResponse;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * Critérios de aceite da issue 53 pela tela, com requisições HTTP reais: a projeção do quiz e o registro das
 * contagens e dos presentes (RF-28), com a soma de cada questão até os presentes (RN-27), o caminho até o
 * encerramento (RF-29) e a sessão de controle (RF-30). Mesmo contexto do {@link ProjecaoPelaTelaTest}.
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "lab.teste.contexto=conversa-pela-tela")
@Import(InfraestruturaDeTeste.class)
class QuizPelaTelaTest {

    private static final String SENHA = "uma senha de teste";
    private static final Pattern SESSAO = Pattern.compile("/sessoes/(\\d+)$");

    @LocalServerPort
    private int porta;

    @MockitoBean
    private AdaptadorDeIa adaptador;

    @Autowired
    private CadastroDeUsuarios cadastro;

    @Autowired
    private JdbcTemplate jdbc;

    private DadosDeSessao dados;
    private Navegador professora;
    private long turma;
    private long comQuiz;

    @BeforeEach
    void entrar() throws Exception {
        dados = new DadosDeSessao(jdbc);
        turma = dados.turma();
        comQuiz = dados.cenarioAprovadoComQuiz(dados.idDe(dados.usuario("PROFESSOR")), dados.idDe(dados.usuario("CURADOR")))
                .cenarioId();
        professora = logado(Perfil.PROFESSOR);
    }

    @Test
    void painelLevaAoQuizQueProjetaAsQuestoesEAContagem() throws Exception {
        long sessao = iniciar("SIMULACAO");

        assertThat(professora.get("/sessoes/" + sessao).body()).contains("/sessoes/" + sessao + "/quiz", "Ir para o quiz");
        var corpo = professora.get("/sessoes/" + sessao + "/quiz").body();

        assertThat(corpo)
                .contains("QUIZ DA TURMA", "Questão 1?", "Questão 3?", "Alternativa 1", "Contagem da turma",
                        "Nº de presentes", "name=\"presentes\"", "name=\"q1\"", "name=\"q3\"", "Finalizar quiz")
                .contains("Personagem simulado por Inteligência Artificial");
    }

    /** RF-28: ao finalizar, a projeção volta com o encerramento aberto, para registrar a participação. */
    @Test
    void registraContagensEPresentesEVoltaAoEncerramento() throws Exception {
        long sessao = iniciar("SIMULACAO");

        var resposta = professora.postHtmx("/sessoes/" + sessao + "/quiz",
                "presentes=28&q1=10&q1=8&q1=5&q1=5&q2=0&q2=0&q2=0&q2=0&q3=20&q3=0&q3=0&q3=0");

        assertThat(local(resposta)).endsWith("/sessoes/" + sessao);
        assertThat(jdbc.queryForObject("SELECT presentes FROM sessao WHERE id = ?", Integer.class, sessao)).isEqualTo(28);
        // A questão 2, toda em zero, fica de fora como não aplicada.
        assertThat(jdbc.queryForObject("SELECT sum(quantidade) FROM resultado_quiz WHERE sessao_id = ?", Integer.class, sessao))
                .isEqualTo(48);
        assertThat(professora.get("/sessoes/" + sessao).body())
                .contains("data-abrir-encerramento-ao-carregar=\"true\"", "Quiz registrado");
        // O sinal vai como flash: recarregar a projeção não abre o encerramento de novo.
        assertThat(professora.get("/sessoes/" + sessao).body()).doesNotContain("data-abrir-encerramento-ao-carregar");
    }

    /** O total em long, como no domínio: contagens enormes não estouram na tela que volta com a recusa. */
    @Test
    void contagemEnormeVoltaComOTotalSemEstourar() throws Exception {
        long sessao = iniciar("SIMULACAO");

        var resposta = professora.postHtmx("/sessoes/" + sessao + "/quiz",
                "presentes=30&q1=2000000000&q1=2000000000&q1=0&q1=0&q2=0&q2=0&q2=0&q2=0&q3=0&q3=0&q3=0&q3=0");

        assertThat(resposta.body()).contains("4000000000").doesNotContain("-294967296");
    }

    /** RN-27: a soma de uma questão não passa dos presentes; a tela volta na questão, com o que foi digitado. */
    @Test
    void somaAlemDosPresentesVoltaComAvisoNaQuestao() throws Exception {
        long sessao = iniciar("SIMULACAO");

        var resposta = professora.postHtmx("/sessoes/" + sessao + "/quiz",
                "presentes=10&q1=5&q1=0&q1=0&q1=0&q2=6&q2=6&q2=0&q2=0&q3=0&q3=0&q3=0&q3=0");

        assertThat(resposta.statusCode()).isEqualTo(200);
        assertThat(resposta.body())
                .contains("A soma da questão 2 não pode ultrapassar o número de presentes.")
                .contains("data-atual=\"2\"")
                .containsPattern("name=\"q2\" value=\"6\"");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM resultado_quiz WHERE sessao_id = ?", Integer.class, sessao))
                .isZero();
    }

    @Test
    void semPresentesOuComContagemInvalidaNaoRegistra() throws Exception {
        long sessao = iniciar("SIMULACAO");

        assertThat(professora.postHtmx("/sessoes/" + sessao + "/quiz",
                "presentes=&q1=1&q1=0&q1=0&q1=0&q2=0&q2=0&q2=0&q2=0&q3=0&q3=0&q3=0&q3=0").body())
                .contains("Informe quantos estudantes estavam presentes.");
        assertThat(professora.postHtmx("/sessoes/" + sessao + "/quiz",
                "presentes=5&q1=-1&q1=0&q1=0&q1=0&q2=0&q2=0&q2=0&q2=0&q3=0&q3=0&q3=0&q3=0").body())
                .contains("Use só números inteiros, de 0 para cima, na contagem da questão 1.");
        assertThat(professora.postHtmx("/sessoes/" + sessao + "/quiz",
                "presentes=5&q1=0&q1=0&q1=0&q1=0&q2=0&q2=0&q2=0&q2=0&q3=0&q3=0&q3=0&q3=0").body())
                .contains("Registre a contagem de ao menos uma questão.");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM resultado_quiz WHERE sessao_id = ?", Integer.class, sessao))
                .isZero();
    }

    /** O registro pode ser corrigido depois da aula: a tela volta preenchida e o resumo diz que foi registrado. */
    @Test
    void sessaoEncerradaMostraOQuizEPermiteCorrigir() throws Exception {
        long sessao = iniciar("SIMULACAO");
        professora.postHtmx("/sessoes/" + sessao + "/encerrar", "semRegistro=true");
        assertThat(professora.get("/sessoes/" + sessao + "/encerrada").body()).contains("Quiz da turma", "Aplicar o quiz");

        var resposta = professora.postHtmx("/sessoes/" + sessao + "/quiz",
                "presentes=12&q1=3&q1=3&q1=3&q1=3&q2=0&q2=0&q2=0&q2=0&q3=0&q3=0&q3=0&q3=0");

        assertThat(local(resposta)).endsWith("/sessoes/" + sessao + "/encerrada");
        assertThat(professora.get("/sessoes/" + sessao + "/encerrada").body())
                .contains("Registrado com 12 presentes.", "Corrigir a contagem");
        assertThat(professora.get("/sessoes/" + sessao + "/quiz").body())
                .contains("Já há um registro desta sessão", "value=\"12\"");
    }

    /** RF-30: a aula expositiva aplica o mesmo quiz, sem o aviso de IA. */
    @Test
    void sessaoDeControleAplicaOQuizSemAvisoDeIa() throws Exception {
        long sessao = iniciar("CONTROLE");

        assertThat(professora.get("/sessoes/" + sessao).body()).contains("Ir para o quiz");
        assertThat(professora.get("/sessoes/" + sessao + "/quiz").body())
                .contains("Questão 1?")
                .doesNotContain("Personagem simulado por Inteligência Artificial");
    }

    /** RF-30: a sessão de controle se escolhe na própria preparação; a página inicial não tem atalho à parte. */
    @Test
    void sessaoDeControleSeEscolheNaPreparacao() throws Exception {
        String inicio = professora.get("/").body();
        assertThat(inicio).contains("/sessoes/nova")
                .doesNotContain("Registrar sessão de controle", "/sessoes/nova?tipo=CONTROLE", "Comparar com aula expositiva");
        assertThat(inicio).contains("registre uma aula expositiva");
        // O aviso de IA (RN-14) fica só onde há personagem — projeção e quiz —, não no topo das demais telas.
        String preparacao = professora.get("/sessoes/nova").body();
        assertThat(inicio).doesNotContain("pode conter erros");
        assertThat(preparacao).doesNotContain("pode conter erros").contains("name=\"tipo\" value=\"CONTROLE\"");

        // O parâmetro tipo=CONTROLE continua marcando a aula expositiva (links antigos seguem funcionando).
        assertThat(professora.get("/sessoes/nova?tipo=CONTROLE").body())
                .containsPattern("name=\"tipo\" value=\"CONTROLE\"\\s+checked")
                .doesNotContainPattern("name=\"tipo\" value=\"SIMULACAO\"\\s+checked");
    }

    @Test
    void cenarioSemQuizNaoMostraOQuiz() throws Exception {
        long semQuiz = dados.cenarioAprovado(dados.idDe(dados.usuario("PROFESSOR")), dados.idDe(dados.usuario("CURADOR")))
                .cenarioId();
        long sessao = sessao(professora.postHtmx("/sessoes", "turma=" + turma + "&cenario=" + semQuiz));

        assertThat(professora.get("/sessoes/" + sessao).body()).doesNotContain("Ir para o quiz");
        assertThat(local(professora.postHtmx("/sessoes/" + sessao + "/quiz", "presentes=1"))).endsWith("/sessoes/" + sessao);
    }

    /** RN-10: o quiz é só de quem conduz a sessão. */
    @Test
    void outroProfessorNaoAbreOQuiz() throws Exception {
        long sessao = iniciar("SIMULACAO");

        assertThat(logado(Perfil.PROFESSOR).get("/sessoes/" + sessao + "/quiz").statusCode()).isEqualTo(403);
    }

    // ---------------------------------------------------------------------------------------------
    // Apoio
    // ---------------------------------------------------------------------------------------------

    private long iniciar(String tipo) throws Exception {
        return sessao(professora.postHtmx("/sessoes", "turma=" + turma + "&cenario=" + comQuiz + "&tipo=" + tipo));
    }

    private static long sessao(HttpResponse<String> resposta) {
        var id = SESSAO.matcher(local(resposta));
        assertThat(id.find()).as("redireciona para a projeção: " + local(resposta)).isTrue();
        return Long.parseLong(id.group(1));
    }

    private Navegador logado(Perfil perfil) throws Exception {
        String email = UUID.randomUUID() + "@escola.test";
        cadastro.cadastrar("Profissional", email, SENHA, Set.of(perfil));
        var navegador = new Navegador(porta);
        navegador.entrar(email, SENHA);
        return navegador;
    }

    private static String local(HttpResponse<String> resposta) {
        return resposta.headers().firstValue("Location").orElse("");
    }
}
