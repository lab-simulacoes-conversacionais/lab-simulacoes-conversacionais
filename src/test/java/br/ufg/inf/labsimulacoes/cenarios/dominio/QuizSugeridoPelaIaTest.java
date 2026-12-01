package br.ufg.inf.labsimulacoes.cenarios.dominio;

import static br.ufg.inf.labsimulacoes.cenarios.dominio.ConteudosDeTeste.QUIZ;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

/** RF-27, RN-26 e RN-04: o quiz sugerido pela IA, sem banco nem Spring. */
class QuizSugeridoPelaIaTest {

    private static final long PROFESSORA = 7L;
    private static final long OUTRA_PROFESSORA = 8L;
    private static final long GERACAO = 42L;
    private static final List<String> HABILIDADES = List.of("EF08HI03");
    private static final Revisor CURADORA = new Revisor(20L, true);
    private static final Instant AGORA = Instant.parse("2026-12-01T13:00:00Z");

    // --------------------------------------------------------------------------------------------
    // Formato do RN-26
    // --------------------------------------------------------------------------------------------

    /** Critério de aceite da issue: o quiz gerado respeita o formato do RN-26. */
    @Test
    void quizSugeridoRespeitaOFormatoDoRn26EVemMarcado() {
        QuizDoCenario quiz = QuizDoCenario.sugeridoPelaIa(sugeridas(5), HABILIDADES, GERACAO);

        assertThat(quiz.questoes()).hasSize(5).allSatisfy(questao -> {
            assertThat(questao.alternativas()).hasSize(QuestaoDoQuiz.NUMERO_DE_ALTERNATIVAS);
            assertThat(questao.correta()).isBetween(0, 3);
            assertThat(questao.habilidade()).isIn(HABILIDADES);
        });
        assertThat(quiz.temQuestoesSuficientes()).isTrue();
        assertThat(quiz.avaliaSo(HABILIDADES)).isTrue();
        assertThat(quiz.sugeridoPorIa()).isTrue();
        assertThat(quiz.sugestaoDaIa()).isEqualTo(GERACAO);
    }

    @Test
    void questaoForaDoFormatoFicaDeFora() {
        List<QuestaoSugeridaPelaIa> sugeridas = new ArrayList<>(sugeridas(3));
        sugeridas.add(1, new QuestaoSugeridaPelaIa("Sem enunciado?", "EF08HI03", List.of("a", "b", "c"), 0));
        sugeridas.add(new QuestaoSugeridaPelaIa(" ", "EF08HI03", List.of("a", "b", "c", "d"), 0));
        sugeridas.add(new QuestaoSugeridaPelaIa("Sem correta?", "EF08HI03", List.of("a", "b", "c", "d"), null));
        sugeridas.add(new QuestaoSugeridaPelaIa("Correta fora?", "EF08HI03", List.of("a", "b", "c", "d"), 4));
        sugeridas.add(new QuestaoSugeridaPelaIa("Repetidas?", "EF08HI03", List.of("a", "A", "c", "d"), 0));
        sugeridas.add(new QuestaoSugeridaPelaIa("Em branco?", "EF08HI03", Arrays.asList("a", null, "c", "d"), 0));
        sugeridas.add(new QuestaoSugeridaPelaIa("Sem habilidade?", null, List.of("a", "b", "c", "d"), 0));

        QuizDoCenario quiz = QuizDoCenario.sugeridoPelaIa(sugeridas, HABILIDADES, GERACAO);

        assertThat(quiz.questoes()).extracting(QuestaoDoQuiz::enunciado)
                .containsExactly("Questão 1?", "Questão 2?", "Questão 3?");
    }

    /** RN-26: cada questão avalia uma habilidade do cenário; a IA não escolhe outra. */
    @Test
    void questaoComHabilidadeForaDoCenarioFicaDeFora() {
        List<QuestaoSugeridaPelaIa> sugeridas = new ArrayList<>(sugeridas(3));
        sugeridas.add(new QuestaoSugeridaPelaIa("De Geografia?", "EF08GE01", List.of("a", "b", "c", "d"), 1));

        QuizDoCenario quiz = QuizDoCenario.sugeridoPelaIa(sugeridas, HABILIDADES, GERACAO);

        assertThat(quiz.habilidades()).containsExactly("EF08HI03");
        assertThat(quiz.questoes()).hasSize(3);
    }

    /** O código vem limpo e em maiúsculas, como o autor escreveria. */
    @Test
    void habilidadeEmMinusculasContaComoDoCenario() {
        List<QuestaoSugeridaPelaIa> sugeridas = sugeridas(3).stream()
                .map(q -> new QuestaoSugeridaPelaIa(q.enunciado(), " ef08hi03 ", q.alternativas(), q.correta()))
                .toList();

        assertThat(QuizDoCenario.sugeridoPelaIa(sugeridas, HABILIDADES, GERACAO).habilidades())
                .containsExactly("EF08HI03");
    }

    @Test
    void enunciadoRepetidoEntraUmaVezSo() {
        List<QuestaoSugeridaPelaIa> sugeridas = new ArrayList<>(sugeridas(3));
        sugeridas.add(new QuestaoSugeridaPelaIa("questão 1?", "EF08HI03", List.of("e", "f", "g", "h"), 2));

        assertThat(QuizDoCenario.sugeridoPelaIa(sugeridas, HABILIDADES, GERACAO).questoes()).hasSize(3);
    }

    /** RN-26: o quiz nunca passa de dez questões; o que vier a mais é descartado. */
    @Test
    void quizSugeridoParaNoMaximoDoRn26() {
        QuizDoCenario quiz = QuizDoCenario.sugeridoPelaIa(sugeridas(12), HABILIDADES, GERACAO);

        assertThat(quiz.questoes()).hasSize(QuizDoCenario.MAXIMO_DE_QUESTOES);
        assertThat(quiz.questoes().getLast().enunciado()).isEqualTo("Questão 10?");
    }

    /** RN-26: abaixo do mínimo não há quiz a sugerir, e nada entra no rascunho. */
    @Test
    void menosDeTresQuestoesNoFormatoRecusaASugestao() {
        assertThatThrownBy(() -> QuizDoCenario.sugeridoPelaIa(sugeridas(2), HABILIDADES, GERACAO))
                .isInstanceOf(QuizSugeridoInvalido.class)
                .hasMessageContaining("só 2 questões")
                .hasMessageContaining("RN-26");
        assertThatThrownBy(() -> QuizDoCenario.sugeridoPelaIa(null, HABILIDADES, GERACAO))
                .isInstanceOf(QuizSugeridoInvalido.class);
    }

    // --------------------------------------------------------------------------------------------
    // Marca do quiz (RN-04)
    // --------------------------------------------------------------------------------------------

    @Test
    void quizEscritoPeloAutorNaoTemAMarca() {
        assertThat(QUIZ.sugeridoPorIa()).isFalse();
        assertThat(QUIZ.sugestaoDaIa()).isNull();
    }

    @Test
    void metadadosSemAMarcaOuMarcaSemQuestoesNaoExistem() {
        assertThatThrownBy(() -> new QuizDoCenario(QUIZ.questoes(), false, GERACAO))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("marca");
        assertThatThrownBy(() -> new QuizDoCenario(List.of(), true, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("sem questões");
    }

    /** A retenção pode apagar os metadados da geração, mas o quiz continua marcado. */
    @Test
    void marcaNaoDependeDosMetadadosDaGeracao() {
        assertThat(new QuizDoCenario(QUIZ.questoes(), true, null).sugeridoPorIa()).isTrue();
    }

    // --------------------------------------------------------------------------------------------
    // Rascunho que recebe o quiz (RF-27, RN-04)
    // --------------------------------------------------------------------------------------------

    @Test
    void quizSugeridoEntraNoRascunhoDoAutorSemMudarOResto() {
        Cenario rascunho = rascunhoSemQuiz();

        Cenario comQuiz = rascunho.comQuizSugerido(PROFESSORA, quizSugerido());

        assertThat(comQuiz.versao().conteudo().quiz()).isEqualTo(quizSugerido());
        assertThat(comQuiz.versao().conteudo().comQuiz(QuizDoCenario.vazio()))
                .isEqualTo(rascunho.versao().conteudo());
        assertThat(comQuiz.versao().numero()).isEqualTo(rascunho.versao().numero());
        assertThat(comQuiz.versao().status()).isEqualTo(StatusDaVersao.RASCUNHO);
        // O cenário criado do zero não ganha a marca: só o quiz veio da IA.
        assertThat(comQuiz.sugeridoPorIa()).isFalse();
    }

    @Test
    void soOAutorRecebeOQuizSugerido() {
        assertThatThrownBy(() -> rascunhoSemQuiz().exigirSugestaoDeQuiz(OUTRA_PROFESSORA))
                .isInstanceOf(SugestaoDeQuizNaoPermitida.class)
                .hasMessageContaining("Só o autor");
    }

    /** O rascunho não guarda histórico: a sugestão não pode apagar o quiz que o autor escreveu. */
    @Test
    void rascunhoComQuizRecusaASugestao() {
        Cenario comQuiz = Cenario.novo(PROFESSORA, ConteudosDeTeste.completo());

        assertThatThrownBy(() -> comQuiz.exigirSugestaoDeQuiz(PROFESSORA))
                .isInstanceOf(SugestaoDeQuizNaoPermitida.class)
                .hasMessageContaining("já tem um quiz")
                // A tela de cadastro do quiz é a da #53: até lá, o autor não tem como apagar as questões.
                .hasMessageNotContaining("apague");
        assertThatThrownBy(() -> comQuiz.comQuizSugerido(PROFESSORA, quizSugerido()))
                .isInstanceOf(SugestaoDeQuizNaoPermitida.class);
    }

    /** RN-26: sem habilidade, nenhuma questão teria o que avaliar. */
    @Test
    void rascunhoSemHabilidadeRecusaASugestao() {
        Cenario semHabilidade = Cenario.novo(PROFESSORA, ConteudosDeTeste.soComTitulo());

        assertThatThrownBy(() -> semHabilidade.exigirSugestaoDeQuiz(PROFESSORA))
                .isInstanceOf(SugestaoDeQuizNaoPermitida.class)
                .hasMessageContaining("habilidade BNCC");
    }

    /** RN-04: a IA nunca altera uma versão que saiu do rascunho. */
    @Test
    void versaoForaDoRascunhoNaoRecebeOQuiz() {
        Cenario emCuradoria = new Cenario(1L, PROFESSORA, StatusDoCenario.EM_CURADORIA, new VersaoDoCenario(
                10L, 1, StatusDaVersao.EM_CURADORIA, conteudoSemQuiz(), PROFESSORA));

        assertThatThrownBy(() -> emCuradoria.exigirSugestaoDeQuiz(PROFESSORA))
                .isInstanceOf(CenarioForaDeRascunho.class);
    }

    @Test
    void quizSemMarcaOuComOutraHabilidadeNaoEntraComoSugerido() {
        Cenario rascunho = rascunhoSemQuiz();
        var deOutraHabilidade = new QuizDoCenario(ConteudosDeTeste.quizDa("EF08GE01").questoes(), true, GERACAO);

        assertThatThrownBy(() -> rascunho.comQuizSugerido(PROFESSORA, QUIZ))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("marca");
        assertThatThrownBy(() -> rascunho.comQuizSugerido(PROFESSORA, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> rascunho.comQuizSugerido(PROFESSORA, deOutraHabilidade))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("habilidades");
    }

    /**
     * RN-04: o formulário manda o quiz sem a marca. Ela continua quando o autor ajusta as questões, na ida
     * e na volta da curadoria e na versão nova.
     */
    @Test
    void marcaContinuaComAsQuestoesAjustadasENasVersoesNovas() {
        Cenario sugerido = rascunhoSemQuiz().comQuizSugerido(PROFESSORA, quizSugerido());
        List<QuestaoDoQuiz> ajustadas = new ArrayList<>(quizSugerido().questoes());
        ajustadas.set(0, ConteudosDeTeste.questao("Questão ajustada?", "Certa", "Errada 1", "Errada 2", "Errada 3"));
        var doFormulario = sugerido.versao().conteudo().comQuiz(new QuizDoCenario(ajustadas));

        Cenario aprovado = sugerido.alterarRascunho(doFormulario)
                .enviarACuradoria(PROFESSORA)
                .aprovar(CURADORA, ConteudosDeTeste.CONFERIDA, AGORA);
        QuizDoCenario daVersaoNova = aprovado.novaVersao(PROFESSORA).versao().conteudo().quiz();

        assertThat(aprovado.versao().conteudo().quiz().questoes().getFirst().enunciado())
                .isEqualTo("Questão ajustada?");
        assertThat(aprovado.versao().conteudo().quiz().sugeridoPorIa()).isTrue();
        assertThat(aprovado.versao().conteudo().quiz().sugestaoDaIa()).isEqualTo(GERACAO);
        assertThat(daVersaoNova.sugeridoPorIa()).isTrue();
    }

    /** Sem questões não há o que conferir: o quiz apagado perde a marca, e o autor pode pedir outro. */
    @Test
    void quizApagadoPerdeAMarca() {
        Cenario sugerido = rascunhoSemQuiz().comQuizSugerido(PROFESSORA, quizSugerido());

        Cenario semQuiz = sugerido.alterarRascunho(sugerido.versao().conteudo().comQuiz(QuizDoCenario.vazio()));

        assertThat(semQuiz.versao().conteudo().quiz().sugeridoPorIa()).isFalse();
        semQuiz.exigirSugestaoDeQuiz(PROFESSORA);
    }

    /** Uma aba aberta antes da sugestão salva o texto sem apagar o quiz gravado depois, nem a marca dele. */
    @Test
    void salvarSemOQuizMantemOQuizGravadoEAMarca() {
        Cenario sugerido = rascunhoSemQuiz().comQuizSugerido(PROFESSORA, quizSugerido());
        var textoNovo = new ConteudoDoCenario("Título da outra aba", conteudoSemQuiz().roteiro(),
                conteudoSemQuiz().curriculo(), conteudoSemQuiz().faixaEtaria(), conteudoSemQuiz().duracaoPrevistaMin());

        Cenario salvo = sugerido.alterarRascunhoMantendoQuiz(textoNovo);

        assertThat(salvo.versao().conteudo().titulo()).isEqualTo("Título da outra aba");
        assertThat(salvo.versao().conteudo().quiz()).isEqualTo(sugerido.versao().conteudo().quiz());
        assertThat(salvo.versao().conteudo().quiz().sugeridoPorIa()).isTrue();
    }

    @Test
    void salvarSemOQuizForaDoRascunhoERecusado() {
        Cenario emCuradoria = rascunhoSemQuiz().comQuizSugerido(PROFESSORA, quizSugerido()).enviarACuradoria(PROFESSORA);

        assertThatThrownBy(() -> emCuradoria.alterarRascunhoMantendoQuiz(conteudoSemQuiz()))
                .isInstanceOf(CenarioForaDeRascunho.class);
    }

    @Test
    void quizDoAutorContinuaSemMarca() {
        Cenario rascunho = rascunhoSemQuiz();

        Cenario comQuiz = rascunho.alterarRascunho(rascunho.versao().conteudo().comQuiz(QUIZ));

        assertThat(comQuiz.versao().conteudo().quiz().sugeridoPorIa()).isFalse();
    }

    private static Cenario rascunhoSemQuiz() {
        return new Cenario(1L, PROFESSORA, StatusDoCenario.RASCUNHO,
                new VersaoDoCenario(10L, 1, StatusDaVersao.RASCUNHO, conteudoSemQuiz(), PROFESSORA));
    }

    private static ConteudoDoCenario conteudoSemQuiz() {
        return ConteudosDeTeste.completo().comQuiz(QuizDoCenario.vazio());
    }

    private static QuizDoCenario quizSugerido() {
        return QuizDoCenario.sugeridoPelaIa(sugeridas(3), HABILIDADES, GERACAO);
    }

    /** Questões completas, com a correta em posições diferentes, como o prompt pede. */
    private static List<QuestaoSugeridaPelaIa> sugeridas(int quantas) {
        return IntStream.rangeClosed(1, quantas)
                .mapToObj(n -> new QuestaoSugeridaPelaIa(
                        "Questão " + n + "?", "EF08HI03",
                        List.of("A" + n, "B" + n, "C" + n, "D" + n), n % QuestaoDoQuiz.NUMERO_DE_ALTERNATIVAS))
                .toList();
    }
}
