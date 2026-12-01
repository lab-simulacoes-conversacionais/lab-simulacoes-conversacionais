package br.ufg.inf.labsimulacoes.cenarios.dominio;

import static br.ufg.inf.labsimulacoes.cenarios.dominio.ConteudosDeTeste.CURRICULO;
import static br.ufg.inf.labsimulacoes.cenarios.dominio.ConteudosDeTeste.QUIZ;
import static br.ufg.inf.labsimulacoes.cenarios.dominio.ConteudosDeTeste.ROTEIRO;
import static br.ufg.inf.labsimulacoes.cenarios.dominio.ConteudosDeTeste.questao;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

/** RF-27, RN-26: quiz de 3 a 10 questões, 4 alternativas, 1 correta, cada uma ligada a uma habilidade. */
class QuizDoCenarioTest {

    private static final List<String> ALTERNATIVAS = List.of("1906", "1890", "1920", "1945");

    // --------------------------------------------------------------------------------------------
    // Questão
    // --------------------------------------------------------------------------------------------

    @Test
    void questaoGuardaOsTextosLimposEACorreta() {
        var questao = new QuestaoDoQuiz(
                "  Em que ano foi o voo?  ", " ef08hi03 ", List.of(" 1906", "1890 ", "1920", "1945"), 0);

        assertThat(questao.enunciado()).isEqualTo("Em que ano foi o voo?");
        assertThat(questao.habilidade()).isEqualTo("EF08HI03");
        assertThat(questao.alternativas()).containsExactly("1906", "1890", "1920", "1945");
        assertThat(questao.alternativaCorreta()).isEqualTo("1906");
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "   "})
    void questaoPrecisaDeEnunciado(String vazio) {
        assertThatThrownBy(() -> new QuestaoDoQuiz(vazio, "EF08HI03", ALTERNATIVAS, 0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("enunciado");
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "   "})
    void questaoPrecisaDeUmaHabilidadeDaBncc(String vazia) {
        assertThatThrownBy(() -> new QuestaoDoQuiz("Em que ano?", vazia, ALTERNATIVAS, 0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("habilidade da BNCC");
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 3, 5})
    void questaoTemExatamenteQuatroAlternativas(int quantas) {
        List<String> alternativas = IntStream.range(0, quantas).mapToObj(i -> "Alternativa " + i).toList();

        assertThatThrownBy(() -> new QuestaoDoQuiz("Em que ano?", "EF08HI03", alternativas, 0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("4 alternativas");
    }

    @Test
    void questaoSemAlternativasNaoEAceita() {
        assertThatThrownBy(() -> new QuestaoDoQuiz("Em que ano?", "EF08HI03", null, 0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("4 alternativas");
    }

    @Test
    void alternativaEmBrancoNaoConta() {
        List<String> comBranco = Arrays.asList("1906", " ", null, "1945");

        assertThatThrownBy(() -> new QuestaoDoQuiz("Em que ano?", "EF08HI03", comBranco, 0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("em branco");
    }

    @Test
    void alternativasRepetidasDeixariamMenosDeQuatroOpcoes() {
        List<String> repetidas = List.of("1906", "1890", "1906 ", "1945");

        assertThatThrownBy(() -> new QuestaoDoQuiz("Em que ano?", "EF08HI03", repetidas, 0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("repetidas");
    }

    @Test
    void alternativasQueSoMudamAsMaiusculasSaoRepetidas() {
        List<String> repetidas = List.of("Paris", "paris", "Londres", "Roma");

        assertThatThrownBy(() -> new QuestaoDoQuiz("Onde?", "EF08HI03", repetidas, 0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("repetidas");
    }

    @ParameterizedTest
    @ValueSource(ints = {-1, 4})
    void questaoTemUmaCorretaEntreAsQuatro(int posicao) {
        assertThatThrownBy(() -> new QuestaoDoQuiz("Em que ano?", "EF08HI03", ALTERNATIVAS, posicao))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("alternativa correta");
    }

    @Test
    void questaoEmUmaLinhaMostraAHabilidadeEACorreta() {
        var questao = new QuestaoDoQuiz("Em que ano?", "EF08HI03", ALTERNATIVAS, 1);

        assertThat(questao.comoTexto())
                .isEqualTo("Em que ano? [EF08HI03]: (a) 1906; (b) 1890 (correta); (c) 1920; (d) 1945");
    }

    // --------------------------------------------------------------------------------------------
    // Quiz
    // --------------------------------------------------------------------------------------------

    @Test
    void quizNuloFicaVazio() {
        assertThat(new QuizDoCenario(null).questoes()).isEmpty();
        assertThat(QuizDoCenario.vazio().questoes()).isEmpty();
    }

    @Test
    void quizAceitaAteDezQuestoes() {
        assertThat(new QuizDoCenario(questoes(QuizDoCenario.MAXIMO_DE_QUESTOES)).questoes()).hasSize(10);
    }

    @Test
    void quizNuncaPassaDeDezQuestoesNemNoRascunho() {
        assertThatThrownBy(() -> new QuizDoCenario(questoes(QuizDoCenario.MAXIMO_DE_QUESTOES + 1)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("no máximo 10");
    }

    @Test
    void quizNaoMudaQuandoAListaOriginalMuda() {
        var original = new ArrayList<>(questoes(3));
        var quiz = new QuizDoCenario(original);

        original.clear();

        assertThat(quiz.questoes()).hasSize(3);
    }

    @Test
    void habilidadesDoQuizSaoAsDasQuestoesSemRepetir() {
        var quiz = new QuizDoCenario(List.of(
                questao("Primeira?", "Sim", "Não", "Talvez", "Nunca"),
                new QuestaoDoQuiz("Segunda?", "EF08HI01", ALTERNATIVAS, 0),
                questao("Terceira?", "Sim", "Não", "Talvez", "Nunca")));

        assertThat(quiz.habilidades()).containsExactly("EF08HI03", "EF08HI01");
    }

    // --------------------------------------------------------------------------------------------
    // Pendências no envio à curadoria
    // --------------------------------------------------------------------------------------------

    @Test
    void conteudoSemQuizNaoVaiACuradoria() {
        var semQuiz = ConteudosDeTeste.completo().comQuiz(QuizDoCenario.vazio());

        assertThat(semQuiz.pendencias()).containsExactly(PendenciaDoCenario.QUIZ);
    }

    @Test
    void quizComMenosDeTresQuestoesEPendencia() {
        var duasQuestoes = ConteudosDeTeste.completo().comQuiz(new QuizDoCenario(QUIZ.questoes().subList(0, 2)));

        assertThat(duasQuestoes.pendencias()).containsExactly(PendenciaDoCenario.QUIZ);
    }

    @Test
    void quizComTresQuestoesBasta() {
        assertThat(ConteudosDeTeste.completo().comQuiz(new QuizDoCenario(questoes(3))).pendencias()).isEmpty();
    }

    @Test
    void questaoLigadaAHabilidadeQueNaoEDoCenarioEPendencia() {
        var fora = new QuestaoDoQuiz("Quando chegou a família real?", "EF08HI01", ALTERNATIVAS, 0);
        var conteudo = ConteudosDeTeste.completo().comQuiz(new QuizDoCenario(List.of(
                QUIZ.questoes().get(0), QUIZ.questoes().get(1), fora)));

        assertThat(conteudo.pendencias()).containsExactly(PendenciaDoCenario.QUIZ_FORA_DAS_HABILIDADES);
    }

    /** O autor pode tirar a habilidade do cenário depois de escrever a questão; o rascunho fica salvo. */
    @Test
    void habilidadeTiradaDoCenarioDepoisDoQuizViraPendencia() {
        var semAHabilidade = new VinculoCurricular(CURRICULO.componente(), CURRICULO.etapa(), CURRICULO.ano(),
                List.of("EF08HI01"));
        var conteudo = new ConteudoDoCenario("O voo do 14-bis", ROTEIRO, semAHabilidade, "13 a 14 anos", 20, QUIZ);

        assertThat(conteudo.pendencias()).containsExactly(PendenciaDoCenario.QUIZ_FORA_DAS_HABILIDADES);
    }

    @Test
    void habilidadesCitadasJuntamAsDoCenarioEAsDoQuiz() {
        var fora = new QuestaoDoQuiz("Quando chegou a família real?", "EF08HI01", ALTERNATIVAS, 0);
        var conteudo = ConteudosDeTeste.completo().comQuiz(new QuizDoCenario(List.of(QUIZ.questoes().get(0), fora)));

        assertThat(conteudo.habilidadesCitadas()).containsExactly("EF08HI03", "EF08HI01");
    }

    @Test
    void exigenciaDesligadaTiraSoAsPendenciasDoQuiz() {
        var fora = new QuestaoDoQuiz("Quando chegou a família real?", "EF08HI01", ALTERNATIVAS, 0);
        var semQuiz = ConteudosDeTeste.completo().comQuiz(QuizDoCenario.vazio());
        var foraDasHabilidades = ConteudosDeTeste.completo().comQuiz(new QuizDoCenario(List.of(
                QUIZ.questoes().get(0), QUIZ.questoes().get(1), fora)));

        assertThat(semQuiz.pendencias(ExigenciaDoQuiz.DESLIGADA)).isEmpty();
        assertThat(foraDasHabilidades.pendencias(ExigenciaDoQuiz.DESLIGADA)).isEmpty();
        assertThat(ConteudosDeTeste.soComTitulo().pendencias(ExigenciaDoQuiz.DESLIGADA))
                .containsExactlyInAnyOrderElementsOf(ConteudosDeTeste.soComTitulo().pendencias().stream()
                        .filter(pendencia -> pendencia != PendenciaDoCenario.QUIZ)
                        .toList());
    }

    @Test
    void exigenciaObrigatoriaEAPadraoDoConteudo() {
        var semQuiz = ConteudosDeTeste.completo().comQuiz(QuizDoCenario.vazio());

        assertThat(semQuiz.pendencias()).isEqualTo(semQuiz.pendencias(ExigenciaDoQuiz.OBRIGATORIO));
        assertThat(ExigenciaDoQuiz.de(true)).isEqualTo(ExigenciaDoQuiz.OBRIGATORIO);
        assertThat(ExigenciaDoQuiz.de(false)).isEqualTo(ExigenciaDoQuiz.DESLIGADA);
    }

    @Test
    void soAsPendenciasDoRn26SaoDoQuiz() {
        assertThat(PendenciaDoCenario.values()).filteredOn(PendenciaDoCenario::doQuiz)
                .containsExactlyInAnyOrder(PendenciaDoCenario.QUIZ, PendenciaDoCenario.QUIZ_FORA_DAS_HABILIDADES);
    }

    @Test
    void conteudoSemQuizInformadoComecaComQuizVazio() {
        assertThat(ConteudosDeTeste.soComTitulo().quiz()).isEqualTo(QuizDoCenario.vazio());
    }

    private static List<QuestaoDoQuiz> questoes(int quantas) {
        return IntStream.rangeClosed(1, quantas)
                .mapToObj(numero -> questao("Questão " + numero + "?", "Certa", "Errada 1", "Errada 2", "Errada 3"))
                .toList();
    }
}
