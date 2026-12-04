package br.ufg.inf.labsimulacoes.sessoes.apresentacao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import br.ufg.inf.labsimulacoes.InfraestruturaDeTeste;
import br.ufg.inf.labsimulacoes.acesso.aplicacao.CadastroDeUsuarios;
import br.ufg.inf.labsimulacoes.acesso.dominio.Perfil;
import br.ufg.inf.labsimulacoes.ia.AdaptadorDeIa;
import br.ufg.inf.labsimulacoes.ia.RespostaDoPersonagem;
import br.ufg.inf.labsimulacoes.ia.ResultadoDaModeracao;
import br.ufg.inf.labsimulacoes.sessoes.DadosDeSessao;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * Critérios de aceite das issues 24 e 32 pela tela, com requisições HTTP reais: preparação da sessão
 * (RF-14), modo projeção com o aviso de IA sempre visível (RF-15, RN-14), os controles do painel com
 * atalho (RF-17, RNF-05) e as perguntas disparadoras só no painel (RF-18). O adaptador de IA é simulado.
 * Mesmo contexto do {@link ConversaPelaTelaTest}.
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "lab.teste.contexto=conversa-pela-tela")
@Import(InfraestruturaDeTeste.class)
class ProjecaoPelaTelaTest {

    private static final String SENHA = "uma senha de teste";
    private static final String AVISO_DE_IA = "Personagem simulado por Inteligência Artificial · pode conter erros";
    private static final Pattern SESSAO = Pattern.compile("/sessoes/(\\d+)$");
    private static final List<String> DISPARADORAS = List.of(
            "Por que o 14-bis era \"mais pesado que o ar\"?",
            "Como você se sentiu no primeiro voo?");

    @LocalServerPort
    private int porta;

    @MockitoBean
    private AdaptadorDeIa adaptador;

    @Autowired
    private CadastroDeUsuarios cadastro;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private StringRedisTemplate redis;

    private DadosDeSessao dados;
    private Navegador professora;
    private long turma;
    private long cenario;

    @BeforeEach
    void entrar() throws Exception {
        dados = new DadosDeSessao(jdbc);
        turma = dados.turma();
        cenario = dados.cenarioAprovado(dados.idDe(dados.usuario("PROFESSOR")), dados.idDe(dados.usuario("CURADOR")))
                .cenarioId();
        professora = logado(Perfil.PROFESSOR);
        when(adaptador.moderar(anyString())).thenReturn(ResultadoDaModeracao.aprovado());
    }

    // ---------------------------------------------------------------------------------------------
    // Preparação (RF-14)
    // ---------------------------------------------------------------------------------------------

    @Test
    void preparacaoListaTurmasECenariosComOEscolhidoMarcado() throws Exception {
        var corpo = professora.get("/sessoes/nova?cenario=" + cenario).body();

        assertThat(corpo)
                .contains("Prepare a conversa")
                .contains("O voo do 14-bis")
                .containsPattern("value=\"" + cenario + "\"\\s+checked")
                .contains("value=\"" + turma + "\"");
    }

    /** RF-30: a preparação oferece a aula expositiva, com a simulação marcada como antes. */
    @Test
    void preparacaoOfereceOTipoDaAulaComASimulacaoMarcada() throws Exception {
        var corpo = professora.get("/sessoes/nova").body();

        assertThat(corpo)
                .contains("Escolha o tipo da aula")
                .containsPattern("name=\"tipo\" value=\"SIMULACAO\"\\s+checked")
                .contains("name=\"tipo\" value=\"CONTROLE\"")
                .contains("Aula expositiva");
    }

    @Test
    void iniciarSemEscolherVoltaComAviso() throws Exception {
        var resposta = professora.postHtmx("/sessoes", "cenario=" + cenario);

        assertThat(local(resposta)).endsWith("/sessoes/nova?cenario=" + cenario);
        assertThat(professora.get("/sessoes/nova?cenario=" + cenario).body()).contains("Escolha a turma e o cenário");
    }

    /** RN-10: uma sessão por turma; a segunda volta à preparação com o motivo. */
    @Test
    void turmaComSessaoEmAndamentoNaoComecaOutra() throws Exception {
        iniciar();

        var resposta = professora.postHtmx("/sessoes", "turma=" + turma + "&cenario=" + cenario);

        assertThat(local(resposta)).endsWith("/sessoes/nova?cenario=" + cenario);
        assertThat(professora.get("/sessoes/nova?cenario=" + cenario).body())
                .contains("Esta turma já tem uma sessão em andamento");
    }

    /** RF-30: a sessão de controle começa pelo mesmo formulário, com o tipo, e vai para a projeção. */
    @Test
    void iniciaSessaoDeControleComOMesmoQuiz() throws Exception {
        long comQuiz = dados.cenarioAprovadoComQuiz(dados.idDe(dados.usuario("PROFESSOR")),
                dados.idDe(dados.usuario("CURADOR"))).cenarioId();

        var resposta = professora.postHtmx("/sessoes", "turma=" + turma + "&cenario=" + comQuiz + "&tipo=CONTROLE");

        var id = SESSAO.matcher(local(resposta));
        assertThat(id.find()).as("redireciona para a projeção: " + local(resposta)).isTrue();
        assertThat(jdbc.queryForObject("SELECT tipo FROM sessao WHERE id = ?", String.class, Long.parseLong(id.group(1))))
                .isEqualTo("CONTROLE");
    }

    /** RF-30: o tipo vem do formulário sem depender de maiúsculas. */
    @Test
    void tipoEmMinusculasTambemIniciaSessaoDeControle() throws Exception {
        long comQuiz = dados.cenarioAprovadoComQuiz(dados.idDe(dados.usuario("PROFESSOR")),
                dados.idDe(dados.usuario("CURADOR"))).cenarioId();

        var resposta = professora.postHtmx("/sessoes", "turma=" + turma + "&cenario=" + comQuiz + "&tipo=controle");

        var id = SESSAO.matcher(local(resposta));
        assertThat(id.find()).as("redireciona para a projeção: " + local(resposta)).isTrue();
        assertThat(jdbc.queryForObject("SELECT tipo FROM sessao WHERE id = ?", String.class, Long.parseLong(id.group(1))))
                .isEqualTo("CONTROLE");
    }

    /** RN-30: um tipo desconhecido não vira simulação em silêncio; volta à preparação com o motivo. */
    @Test
    void tipoDesconhecidoNaoComecaSessao() throws Exception {
        var resposta = professora.postHtmx("/sessoes", "turma=" + turma + "&cenario=" + cenario + "&tipo=EXPOSITIVA");

        assertThat(local(resposta)).endsWith("/sessoes/nova?cenario=" + cenario);
        assertThat(professora.get("/sessoes/nova?cenario=" + cenario).body())
                .contains("Escolha se a aula é uma simulação ou uma aula expositiva.");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM sessao WHERE turma_id = ?", Integer.class, turma)).isZero();
    }

    /** RN-30: sem quiz, a aula expositiva não teria o que comparar; volta à preparação com o motivo. */
    @Test
    void cenarioSemQuizNaoComecaSessaoDeControle() throws Exception {
        var resposta = professora.postHtmx("/sessoes", "turma=" + turma + "&cenario=" + cenario + "&tipo=CONTROLE");

        // A preparação volta com a aula expositiva ainda marcada, para não começar uma simulação por engano.
        assertThat(local(resposta)).endsWith("/sessoes/nova?cenario=" + cenario + "&tipo=CONTROLE");
        assertThat(professora.get("/sessoes/nova?cenario=" + cenario + "&tipo=CONTROLE").body())
                .contains("Este cenário ainda não tem quiz.")
                .containsPattern("name=\"tipo\" value=\"CONTROLE\"\\s+checked");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM sessao WHERE turma_id = ?", Integer.class, turma)).isZero();
    }

    /** RF-30: a pergunta na sessão de controle é recusada na área de avisos, sem chegar ao provedor. */
    @Test
    void perguntaNaSessaoDeControleMostraAviso() throws Exception {
        long comQuiz = dados.cenarioAprovadoComQuiz(dados.idDe(dados.usuario("PROFESSOR")),
                dados.idDe(dados.usuario("CURADOR"))).cenarioId();
        var inicio = professora.postHtmx("/sessoes", "turma=" + turma + "&cenario=" + comQuiz + "&tipo=CONTROLE");
        var id = SESSAO.matcher(local(inicio));
        assertThat(id.find()).isTrue();

        var resposta = professora.perguntar(Long.parseLong(id.group(1)), "Quem inventou o avião?");

        assertThat(resposta.statusCode()).isEqualTo(409);
        assertThat(resposta.headers().firstValue("HX-Retarget")).contains("#aviso-da-sessao");
        assertThat(resposta.body()).contains("Esta é uma sessão de controle");
        verify(adaptador, never()).moderar(anyString());
    }

    /** RF-30: a aula expositiva não mostra o aviso de IA, o campo da pergunta, a contagem nem as disparadoras. */
    @Test
    void projecaoDaSessaoDeControleEscondeAConversa() throws Exception {
        long comQuiz = dados.cenarioAprovadoComQuiz(dados.idDe(dados.usuario("PROFESSOR")),
                dados.idDe(dados.usuario("CURADOR"))).cenarioId();
        var inicio = professora.postHtmx("/sessoes", "turma=" + turma + "&cenario=" + comQuiz + "&tipo=CONTROLE");
        var id = SESSAO.matcher(local(inicio));
        assertThat(id.find()).isTrue();

        var corpo = professora.get("/sessoes/" + id.group(1)).body();

        assertThat(corpo)
                .contains("Aula expositiva (sessão de controle)")
                .contains("data-pode-perguntar=\"false\"")
                .containsPattern("<form class=\"composer\" data-pergunta [^>]*hidden")
                .contains("data-atalho=\"p\"").contains("data-atalho=\"e\"")
                .doesNotContain(AVISO_DE_IA)
                .doesNotContain("/40 perguntas")
                .doesNotContain("data-atalho=\"r\"")
                .doesNotContain("data-atalho=\"s\"")
                .doesNotContain("Perguntas disparadoras");
    }

    @Test
    void soOProfessorAbreAPreparacao() throws Exception {
        assertThat(logado(Perfil.CURADOR).get("/sessoes/nova").statusCode()).isEqualTo(403);
        assertThat(logado(Perfil.ADMINISTRADOR).get("/sessoes/nova").statusCode()).isEqualTo(403);
    }

    // ---------------------------------------------------------------------------------------------
    // Modo projeção (RF-15, RN-14, RNF-05)
    // ---------------------------------------------------------------------------------------------

    @Test
    void projecaoMostraOCenarioOAvisoDeIaEOsControlesComAtalho() throws Exception {
        long sessao = iniciar();

        var corpo = professora.get("/sessoes/" + sessao).body();

        assertThat(corpo)
                .contains("O voo do 14-bis")
                .contains("HISTÓRIA · 8º ANO · EF08HI03")
                .contains(AVISO_DE_IA)
                .contains("hx-post=\"/sessoes/" + sessao + "/perguntas\"")
                .contains("0/40 perguntas")
                .contains("data-atalho=\"p\"").contains("<kbd>P</kbd>")
                .contains("data-atalho=\"r\"").contains("data-atalho=\"e\"")
                .contains("Em andamento")
                .containsPattern("/webjars/htmx-ext-sse/[\\d.]+/sse\\.js")
                .doesNotContain("sse-connect");
    }

    /** Só o professor que iniciou a sessão a vê (RN-10). */
    @Test
    void outroProfessorNaoVeASessao() throws Exception {
        long sessao = iniciar();

        assertThat(logado(Perfil.PROFESSOR).get("/sessoes/" + sessao).statusCode()).isEqualTo(403);
    }

    /** RNF-04: a pergunta sem resposta reabre o canal quando a tela é carregada de novo. */
    @Test
    void perguntaPendenteReabreOCanalAoCarregar() throws Exception {
        long sessao = iniciar();
        professora.perguntar(sessao, "Quando foi o voo?");

        var corpo = professora.get("/sessoes/" + sessao).body();

        assertThat(corpo).contains("Quando foi o voo?").contains("sse-connect=\"/sessoes/" + sessao + "/resposta\"");
    }

    @Test
    void conversaRespondidaApareceAoCarregarEContaNoPainel() throws Exception {
        long sessao = iniciar();
        respondeCom("Foi em 1906.");
        professora.perguntar(sessao, "Quando foi o voo?");
        professora.resposta(sessao);

        var corpo = professora.get("/sessoes/" + sessao).body();

        assertThat(corpo).contains("Quando foi o voo?").contains("Foi em 1906.").contains("1/40 perguntas")
                .doesNotContain("sse-connect");
    }

    // ---------------------------------------------------------------------------------------------
    // Controles (RF-17)
    // ---------------------------------------------------------------------------------------------

    @Test
    void pausarERetomarDevolvemOPainelAtualizado() throws Exception {
        long sessao = iniciar();

        var pausada = professora.postHtmx("/sessoes/" + sessao + "/pausar", "");
        var retomada = professora.postHtmx("/sessoes/" + sessao + "/retomar", "");

        assertThat(pausada.statusCode()).isEqualTo(200);
        assertThat(pausada.body())
                .contains("id=\"painel\"").contains("Pausada").contains("Retomar")
                .contains("data-pode-perguntar=\"false\"");
        assertThat(retomada.body()).contains("Em andamento").contains("Pausar").contains("data-pode-perguntar=\"true\"");
    }

    /** A recusa vai para a área de avisos da tela, como as da pergunta. */
    @Test
    void pausarDuasVezesMostraAviso() throws Exception {
        long sessao = iniciar();
        professora.postHtmx("/sessoes/" + sessao + "/pausar", "");

        var resposta = professora.postHtmx("/sessoes/" + sessao + "/pausar", "");

        assertThat(resposta.statusCode()).isEqualTo(409);
        assertThat(resposta.headers().firstValue("HX-Retarget")).contains("#aviso-da-sessao");
        assertThat(resposta.body()).contains("A sessão já estava assim");
    }

    // ---------------------------------------------------------------------------------------------
    // Controle de tempo (RF-19, RN-17)
    // ---------------------------------------------------------------------------------------------

    /** O cronômetro da tela recebe o previsto do cenário (20 min) e o limite de 50 minutos. */
    @Test
    void painelLevaOPrevistoEOLimiteAoCronometro() throws Exception {
        long sessao = iniciar();

        String painel = painelDe(professora.get("/sessoes/" + sessao).body());

        assertThat(painel).contains("data-previsto=\"1200\"").contains("data-limite=\"3000\"")
                .containsPattern("data-aviso-previsto[^>]*hidden");
    }

    /** Critério de aceite: o aviso do previsto não interrompe a conversa. */
    @Test
    void tempoPrevistoAtingidoAvisaSemPausar() throws Exception {
        long sessao = iniciar();
        recuarInicio(sessao, 21);

        String painel = professora.get("/sessoes/" + sessao + "/painel").body();

        assertThat(painel).contains("O tempo previsto de 20 min foi atingido. A conversa pode continuar.")
                .doesNotContainPattern("data-aviso-previsto[^>]*hidden")
                .contains("Em andamento")
                .contains("data-pode-perguntar=\"true\"");
    }

    /** Critério de aceite: aos 50 minutos a sessão pausa, e retomar pede a confirmação do professor. */
    @Test
    void aosCinquentaMinutosOPainelMostraAPausaEPedeConfirmacao() throws Exception {
        long sessao = iniciar();
        recuarInicio(sessao, 52);

        String painel = professora.get("/sessoes/" + sessao + "/painel").body();

        assertThat(painel).contains("Pausada")
                .contains("A sessão chegou a 50 minutos de conversa, uma hora-aula, e foi pausada.")
                .contains("hx-confirm=\"A sessão já tem 50 minutos de conversa, uma hora-aula. Continuar mesmo assim?\"")
                .contains("data-pode-perguntar=\"false\"");
        var retomada = professora.postHtmx("/sessoes/" + sessao + "/retomar", "");
        assertThat(retomada.body()).contains("Em andamento").doesNotContain("hx-confirm=\"A sessão já tem 50");
    }

    // ---------------------------------------------------------------------------------------------
    // Cenário suspenso (RF-25, RN-25)
    // ---------------------------------------------------------------------------------------------

    /**
     * RN-25: pausada pela suspensão, o painel avisa o professor e deixa retomar, depois de corrigir o erro com a
     * turma, ou encerrar. A retomada vale com o cenário ainda suspenso.
     */
    @Test
    void sessaoPausadaPelaSuspensaoMostraOAvisoERetomarEEncerrar() throws Exception {
        long sessao = iniciar();
        suspenderDuranteASessao(sessao);

        String painel = professora.get("/sessoes/" + sessao + "/painel").body();

        assertThat(painel).contains("Pausada")
                .contains("O cenário foi suspenso pela curadoria e a sessão foi pausada. "
                        + "Corrija o erro com a turma e retome, ou encerre a sessão.")
                .contains("hx-post=\"/sessoes/" + sessao + "/retomar\"").contains("Retomar")
                .contains("data-abrir-encerramento").contains("Encerrar")
                .doesNotContain("hx-confirm=\"A sessão já tem 50")
                .doesNotContain("Encerre a sessão e escolha outro cenário");
        var retomada = professora.postHtmx("/sessoes/" + sessao + "/retomar", "");
        assertThat(retomada.body()).contains("Em andamento").contains("data-pode-perguntar=\"true\"");
    }

    /** RN-25: com o cenário suspenso, a sessão nova não começa, e a preparação diz o motivo provável. */
    @Test
    void cenarioSuspensoNaoComecaSessaoNova() throws Exception {
        jdbc.update("UPDATE cenario SET status = 'SUSPENSO' WHERE id = ?", cenario);

        var resposta = professora.postHtmx("/sessoes", "turma=" + turma + "&cenario=" + cenario);

        assertThat(local(resposta)).endsWith("/sessoes/nova?cenario=" + cenario);
        assertThat(professora.get("/sessoes/nova?cenario=" + cenario).body())
                .contains("Este cenário não está aprovado agora (pode ter sido suspenso pela curadoria). "
                        + "Escolha outro da biblioteca.")
                .doesNotContainPattern("value=\"" + cenario + "\"\\s+checked");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM sessao WHERE turma_id = ?", Integer.class, turma)).isZero();
    }

    /** O suspenso sai da biblioteca: o detalhe, que tinha o botão de iniciar a sessão, volta para a lista. */
    @Test
    void cenarioSuspensoSaiDaBibliotecaSemOBotaoDeIniciar() throws Exception {
        String iniciarSessao = "href=\"/sessoes/nova?cenario=" + cenario + "\"";
        assertThat(professora.get("/biblioteca/" + cenario).body()).contains(iniciarSessao);

        jdbc.update("UPDATE cenario SET status = 'SUSPENSO' WHERE id = ?", cenario);

        var detalhe = professora.get("/biblioteca/" + cenario);
        assertThat(detalhe.statusCode()).isEqualTo(302);
        assertThat(local(detalhe)).endsWith("/biblioteca");
        assertThat(professora.get("/biblioteca").body())
                .contains("Este cenário não está disponível na biblioteca.")
                .doesNotContain(iniciarSessao);
    }

    /** A pergunta que chega depois dos 50 minutos é recusada, e a tela pede o painel de novo. */
    @Test
    void perguntaDepoisDosCinquentaMinutosAtualizaOPainel() throws Exception {
        long sessao = iniciar();
        recuarInicio(sessao, 51);

        var resposta = professora.postHtmx("/sessoes/" + sessao + "/perguntas", "texto=Como+o+14-bis+voou%3F");

        assertThat(resposta.statusCode()).isEqualTo(409);
        assertThat(resposta.headers().firstValue("HX-Trigger")).contains("sessao-mudou");
        assertThat(resposta.body()).contains("A sessão está pausada");
    }

    /** RN-19: reiniciar limpa a tela; a conversa continua registrada. */
    @Test
    void reiniciarLimpaAConversaDaTela() throws Exception {
        long sessao = iniciar();
        respondeCom("Foi em 1906.");
        professora.perguntar(sessao, "Quando foi o voo?");
        professora.resposta(sessao);

        var resposta = professora.postHtmx("/sessoes/" + sessao + "/reiniciar", "");

        assertThat(resposta.body()).contains("id=\"painel\"").contains("hx-swap-oob=\"true\"");
        assertThat(professora.get("/sessoes/" + sessao).body()).doesNotContain("Quando foi o voo?");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM mensagem WHERE sessao_id = ?", Integer.class, sessao))
                .isEqualTo(2);
    }

    /** RF-29, RN-10: quem sai da projeção acha a sessão não encerrada em Sessões recentes e volta para encerrá-la. */
    @Test
    void sessoesRecentesLevamDeVoltaASessaoNaoEncerrada() throws Exception {
        long sessao = iniciar();
        String volta = "href=\"/sessoes/" + sessao + "\"";

        assertThat(professora.get("/sessoes/revisao").body()).contains("Não encerrada", "Voltar e encerrar", volta);
        assertThat(professora.get("/").body()).doesNotContain("Voltar e encerrar");
        // Só a do próprio professor aparece.
        assertThat(logado(Perfil.PROFESSOR).get("/sessoes/revisao").body()).doesNotContain(volta);

        professora.postHtmx("/sessoes/" + sessao + "/encerrar", "nota=4");

        assertThat(professora.get("/sessoes/revisao").body()).doesNotContain("Voltar e encerrar");
    }

    @Test
    void encerrarLevaAoResumo() throws Exception {
        long sessao = iniciar();

        var resposta = professora.postHtmx("/sessoes/" + sessao + "/encerrar", "nota=4");

        assertThat(resposta.headers().firstValue("HX-Redirect")).contains("/sessoes/" + sessao + "/encerrada");
        assertThat(local(professora.get("/sessoes/" + sessao))).endsWith("/sessoes/" + sessao + "/encerrada");
        assertThat(professora.get("/sessoes/" + sessao + "/encerrada").body())
                .contains("Boa conversa!")
                .contains("O voo do 14-bis")
                .contains("Perguntas");
    }

    // ---------------------------------------------------------------------------------------------
    // Participação da turma no encerramento (RF-29, RN-28)
    // ---------------------------------------------------------------------------------------------

    /**
     * O modal é o único caminho que encerra: o botão Encerrar do painel e o atalho E só o abrem. Ele pede a
     * participação em 5 opções com rótulo, os nomes do RN-28 só no 1, no 3 e no 5, e tem os dois envios.
     */
    @Test
    void modalDeEncerramentoPedeAParticipacaoDaTurma() throws Exception {
        long sessao = iniciar();

        String corpo = professora.get("/sessoes/" + sessao).body();
        String modal = trecho(corpo, "<dialog class=\"modal\" id=\"encerramento\"", "</dialog>");

        assertThat(modal)
                .contains("hx-post=\"/sessoes/" + sessao + "/encerrar\"")
                .contains("<fieldset class=\"engajamento\" role=\"radiogroup\" aria-required=\"true\"")
                .contains("<legend>Participação da turma</legend>")
                .contains("<small>Quase ninguém</small>")
                .contains("<small>Cerca de metade</small>")
                .contains("<small>Praticamente todos</small>")
                .contains("name=\"semRegistro\" value=\"true\">Encerrar sem registrar</button>")
                .contains("type=\"submit\">Encerrar sessão</button>")
                .doesNotContain("role=\"alert\"");
        for (int nota = 1; nota <= 5; nota++) {
            assertThat(modal).containsPattern(
                    "<label class=\"engajamento-opcao\">\\s*<input type=\"radio\" name=\"nota\" value=\"" + nota + "\">");
        }
        assertThat(Pattern.compile("name=\"nota\"").matcher(modal).results().count()).isEqualTo(5);
        assertThat(Pattern.compile("<small>").matcher(modal).results().count()).isEqualTo(3);
        // Nenhum outro elemento da tela encerra sem passar pelo modal.
        assertThat(Pattern.compile("/encerrar\"").matcher(corpo).results().count()).isEqualTo(2);
        assertThat(painelDe(corpo)).contains("data-atalho=\"e\" data-abrir-encerramento").doesNotContain("/encerrar");
    }

    /**
     * O Enter dentro do formulário aciona o primeiro botão de envio do HTML: tem de ser "Encerrar sessão", com a
     * nota, e não o "Encerrar sem registrar". Vale para o modal da projeção e para o que volta com a recusa. O
     * visual continua com o "Encerrar sessão" à direita pelo rodapé invertido do app.css.
     */
    @Test
    void enterNoModalEncerraComANotaENaoSemRegistrar() throws Exception {
        long sessao = iniciar();

        String naProjecao = professora.get("/sessoes/" + sessao).body();
        String naRecusa = professora.postHtmx("/sessoes/" + sessao + "/encerrar", "").body();

        for (String pagina : List.of(naProjecao, naRecusa)) {
            List<String> botoes = botoesDoEncerramento(pagina);
            assertThat(botoes).hasSize(3);
            assertThat(botoes.getFirst()).contains("type=\"submit\"").endsWith(">Encerrar sessão")
                    .doesNotContain("semRegistro");
            assertThat(botoes.get(1)).contains("type=\"submit\"").contains("name=\"semRegistro\"")
                    .endsWith(">Encerrar sem registrar");
            assertThat(botoes.get(2)).contains("type=\"button\"").endsWith(">Continuar conversa");
        }
        assertThat(professora.get("/css/app.css").body())
                .contains(".encerramento-form .modal-footer { flex-direction: row-reverse; justify-content: flex-start; }");
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 2, 3, 4, 5})
    void encerraComANotaEscolhida(int nota) throws Exception {
        long sessao = iniciar();

        var resposta = professora.postHtmx("/sessoes/" + sessao + "/encerrar", "nota=" + nota);

        assertThat(resposta.headers().firstValue("HX-Redirect")).contains("/sessoes/" + sessao + "/encerrada");
        assertThat(jdbc.queryForMap(
                        "SELECT status, engajamento::int AS engajamento, perguntas_turma FROM sessao WHERE id = ?", sessao))
                .containsEntry("status", "ENCERRADA")
                .containsEntry("engajamento", nota)
                .containsEntry("perguntas_turma", 0);
    }

    /** RN-28: "Encerrar sem registrar" é uma escolha explícita e vale mesmo com uma nota marcada. */
    @Test
    void encerraSemRegistrarAParticipacao() throws Exception {
        long sessao = iniciar();

        var resposta = professora.postHtmx("/sessoes/" + sessao + "/encerrar", "nota=2&semRegistro=true");

        assertThat(resposta.headers().firstValue("HX-Redirect")).contains("/sessoes/" + sessao + "/encerrada");
        assertThat(jdbc.queryForMap(
                        "SELECT status, engajamento, perguntas_turma, respostas_ia FROM sessao WHERE id = ?", sessao))
                .containsEntry("status", "ENCERRADA")
                .containsEntry("engajamento", null)
                .containsEntry("perguntas_turma", 0)
                .containsEntry("respostas_ia", 0);
    }

    /** Sem nota e sem o "sem registrar", ou com uma nota inválida, o mesmo modal volta com o aviso. */
    @ParameterizedTest
    @ValueSource(strings = {"", "nota=", "nota=0", "nota=6", "nota=-1", "nota=abc", "nota=3.5", "semRegistro=talvez"})
    void escolhaInvalidaDevolveOModalComOAvisoENaoEncerra(String corpo) throws Exception {
        long sessao = iniciar();

        var resposta = professora.postHtmx("/sessoes/" + sessao + "/encerrar", corpo);

        assertThat(resposta.statusCode()).isEqualTo(200);
        assertThat(resposta.headers().firstValue("HX-Redirect")).isEmpty();
        assertThat(resposta.body())
                .contains("<form id=\"encerramento-form\"")
                .containsPattern("<p id=\"encerramento-erro\" class=\"field-error\" role=\"alert\"[^>]*>"
                        + "Escolha a participação da turma, de 1 \\(quase ninguém\\) a 5")
                .contains("A sessão continua aberta.")
                .contains("aria-describedby=\"engajamento-ajuda encerramento-erro\"")
                .contains("<legend>Participação da turma</legend>");
        assertThat(jdbc.queryForMap("SELECT status, engajamento, perguntas_turma FROM sessao WHERE id = ?", sessao))
                .containsEntry("status", "EM_ANDAMENTO")
                .containsEntry("engajamento", null)
                .containsEntry("perguntas_turma", null);
    }

    /** RN-10: outro professor não encerra a sessão, nem com uma nota válida nem com uma inválida. */
    @Test
    void outroProfessorNaoEncerraASessao() throws Exception {
        long sessao = iniciar();
        Navegador outro = logado(Perfil.PROFESSOR);

        assertThat(outro.postHtmx("/sessoes/" + sessao + "/encerrar", "nota=3").statusCode()).isEqualTo(403);
        assertThat(outro.postHtmx("/sessoes/" + sessao + "/encerrar", "nota=9").statusCode()).isEqualTo(403);
        assertThat(jdbc.queryForObject("SELECT status FROM sessao WHERE id = ?", String.class, sessao))
                .isEqualTo("EM_ANDAMENTO");
    }

    /**
     * O resumo lê o que foi gravado no encerramento, e não refaz a conta: os valores no banco foram trocados por
     * outros, que a conversa real não daria.
     */
    @Test
    void resumoMostraOsValoresGravados() throws Exception {
        long sessao = iniciar();
        professora.postHtmx("/sessoes/" + sessao + "/encerrar", "nota=3");
        jdbc.update("""
                UPDATE sessao SET perguntas_turma = 7, respostas_ia = 5, duracao_efetiva_seg = 1260, tempo_pausa_seg = 180
                WHERE id = ?""", sessao);

        String resumo = professora.get("/sessoes/" + sessao + "/encerrada").body();

        assertThat(resumo)
                .contains("Participação da turma: <strong>3 de 5 · Cerca de metade</strong>")
                .contains("<strong>7</strong><span>Perguntas</span>")
                .contains("<strong>5</strong><span>Respostas</span>")
                .contains("<strong>21 min</strong><span>De conversa</span>")
                .contains("<strong>3 min</strong><span>Em pausa</span>")
                .doesNotContain("Participação não registrada")
                .doesNotContain("#53");
    }

    /** O 2 e o 4 não têm nome no RN-28: o resumo mostra só o número. */
    @Test
    void resumoDeNotaSemRotuloMostraSoONumero() throws Exception {
        long sessao = iniciar();
        professora.postHtmx("/sessoes/" + sessao + "/encerrar", "nota=2");

        assertThat(professora.get("/sessoes/" + sessao + "/encerrada").body())
                .contains("Participação da turma: <strong>2 de 5</strong>");
    }

    @Test
    void resumoSemNotaMostraOsContadores() throws Exception {
        long sessao = iniciar();
        professora.postHtmx("/sessoes/" + sessao + "/encerrar", "semRegistro=true");

        assertThat(professora.get("/sessoes/" + sessao + "/encerrada").body())
                .contains("Participação não registrada")
                .contains("<strong>0</strong><span>Perguntas</span>")
                .contains("<strong>0</strong><span>Respostas</span>")
                .doesNotContain("Participação da turma:");
    }

    /** A sessão encerrada antes do RF-29 não tem contadores: perguntas e tempos vêm do histórico, como antes. */
    @Test
    void resumoDeSessaoAntigaRefazAContaSemRespostas() throws Exception {
        long sessao = iniciar();
        dados.mensagem(sessao, "TURMA", "Quem é você?");
        jdbc.update("UPDATE sessao SET status = 'ENCERRADA', encerrada_em = now() WHERE id = ?", sessao);
        redis.delete("sessao:" + sessao + ":estado");

        assertThat(professora.get("/sessoes/" + sessao + "/encerrada").body())
                .contains("Participação não registrada")
                .contains("<strong>1</strong><span>Perguntas</span>")
                .contains("<strong>—</strong><span>Respostas</span>")
                .contains("<span>De conversa</span>")
                .contains("<span>Em pausa</span>");
    }

    @Test
    void resumoDeSessaoEmAndamentoVoltaAProjecao() throws Exception {
        long sessao = iniciar();

        assertThat(local(professora.get("/sessoes/" + sessao + "/encerrada"))).endsWith("/sessoes/" + sessao);
    }

    // ---------------------------------------------------------------------------------------------
    // Perguntas disparadoras (RF-18)
    // ---------------------------------------------------------------------------------------------

    /** Critério de aceite da issue 32: as sugestões ficam no painel e nunca na área projetada. */
    @Test
    void perguntasDisparadorasFicamSoNoPainel() throws Exception {
        long sessao = iniciar(cenarioComDisparadoras());

        var corpo = professora.get("/sessoes/" + sessao).body();

        assertThat(painelDe(corpo))
                .contains("Perguntas disparadoras")
                .contains("Por que o 14-bis era &quot;mais pesado que o ar&quot;?")
                .containsPattern("<button type=\"button\" class=\"disparadora\" data-disparadora[^>]*>Como você se sentiu");
        assertThat(areaProjetadaDe(corpo))
                .doesNotContain("Perguntas disparadoras")
                .doesNotContain("mais pesado que o ar")
                .doesNotContain("Como você se sentiu no primeiro voo?");
    }

    /** O painel volta a cada controle e depois de cada resposta, sempre com as sugestões. */
    @Test
    void painelAtualizadoMantemAsPerguntasDisparadoras() throws Exception {
        long sessao = iniciar(cenarioComDisparadoras());

        assertThat(professora.get("/sessoes/" + sessao + "/painel").body())
                .contains("Como você se sentiu no primeiro voo?");
    }

    /** Com o campo da pergunta bloqueado, as sugestões que o preencheriam também ficam. */
    @Test
    void sessaoPausadaBloqueiaAsPerguntasDisparadoras() throws Exception {
        long sessao = iniciar(cenarioComDisparadoras());

        var pausada = professora.postHtmx("/sessoes/" + sessao + "/pausar", "").body();
        var retomada = professora.postHtmx("/sessoes/" + sessao + "/retomar", "").body();

        assertThat(pausada).containsPattern("data-disparadora[^>]*disabled");
        assertThat(retomada).contains("data-disparadora").doesNotContainPattern("data-disparadora[^>]*disabled");
    }

    /** O RN-03 não exige perguntas disparadoras; sem elas, o painel diz isso em vez de ficar vazio. */
    @Test
    void cenarioSemPerguntasDisparadorasAvisaNoPainel() throws Exception {
        long sessao = iniciar();

        var corpo = professora.get("/sessoes/" + sessao).body();

        assertThat(painelDe(corpo)).contains("Este cenário não tem perguntas sugeridas.");
        assertThat(corpo).doesNotContain("data-disparadora");
    }

    // ---------------------------------------------------------------------------------------------
    // Apoio
    // ---------------------------------------------------------------------------------------------

    private long iniciar() throws Exception {
        return iniciar(cenario);
    }

    private long iniciar(long cenarioId) throws Exception {
        var resposta = professora.postHtmx("/sessoes", "turma=" + turma + "&cenario=" + cenarioId);
        var id = SESSAO.matcher(local(resposta));
        assertThat(id.find()).as("redireciona para a projeção: " + local(resposta)).isTrue();
        return Long.parseLong(id.group(1));
    }

    /**
     * Simula uma aula longa sem esperar: recua o início da sessão no banco e apaga a chave do Redis,
     * que guarda o início antigo.
     */
    private void recuarInicio(long sessao, int minutos) {
        jdbc.update("UPDATE sessao SET iniciada_em = iniciada_em - make_interval(mins => ?) WHERE id = ?",
                minutos, sessao);
        redis.delete("sessao:" + sessao + ":estado");
    }

    /**
     * Como Cenários e Sessões deixam a sala depois da suspensão (RN-25): o cenário Suspenso e a sessão pausada
     * com o motivo, no banco. A chave do Redis é apagada, e a tela refaz o estado do banco.
     */
    private void suspenderDuranteASessao(long sessao) {
        jdbc.update("UPDATE cenario SET status = 'SUSPENSO' WHERE id = ?", cenario);
        jdbc.update("UPDATE sessao SET status = 'PAUSADA', motivo_pausa = 'CENARIO_SUSPENSO' WHERE id = ?", sessao);
        // Pelo relógio da aplicação, como a pausa grava: o do banco pode estar adiantado.
        jdbc.update("""
                INSERT INTO evento_sessao (sessao_id, tipo, motivo, ocorrido_em)
                VALUES (?, 'PAUSA', 'CENARIO_SUSPENSO', ?)""",
                sessao, Instant.now().truncatedTo(ChronoUnit.MICROS)
                        .atOffset(ZoneOffset.UTC));
        redis.delete("sessao:" + sessao + ":estado");
    }

    private long cenarioComDisparadoras() {
        return dados.cenarioAprovado(
                        dados.idDe(dados.usuario("PROFESSOR")), dados.idDe(dados.usuario("CURADOR")), DISPARADORAS)
                .cenarioId();
    }

    /** A área projetada para a turma: da abertura da seção até onde começa o painel do professor. */
    private static String areaProjetadaDe(String corpo) {
        return trecho(corpo, "<section class=\"projected-area\">", "<aside id=\"painel\"");
    }

    /** Os botões do formulário de encerramento, na ordem do HTML, da abertura da tag até o texto. */
    private static List<String> botoesDoEncerramento(String corpo) {
        String formulario = trecho(corpo, "<form id=\"encerramento-form\"", "</form>");
        return Pattern.compile("<button[^>]*>[^<]*</button>").matcher(formulario).results()
                .map(botao -> botao.group().replaceFirst("</button>$", "").strip())
                .toList();
    }

    private static String painelDe(String corpo) {
        return trecho(corpo, "<aside id=\"painel\"", "</aside>");
    }

    private static String trecho(String corpo, String inicio, String fim) {
        int de = corpo.indexOf(inicio);
        assertThat(de).as("a página tem " + inicio).isNotNegative();
        int ate = corpo.indexOf(fim, de + inicio.length());
        assertThat(ate).as("a página tem " + fim + " depois de " + inicio).isNotNegative();
        return corpo.substring(de, ate);
    }

    private void respondeCom(String texto) {
        when(adaptador.responder(any(), any())).thenAnswer(chamada -> {
            Consumer<String> aoReceber = chamada.getArgument(1);
            aoReceber.accept(texto);
            long metadados = jdbc.queryForObject(
                    "INSERT INTO resposta_ia_meta (provedor, modelo, versao_prompt) VALUES ('openai', 'm', 'v1') RETURNING id",
                    Long.class);
            return new RespostaDoPersonagem(texto, metadados);
        });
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
