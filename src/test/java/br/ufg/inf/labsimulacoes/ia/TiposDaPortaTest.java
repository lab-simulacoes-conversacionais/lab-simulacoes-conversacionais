package br.ufg.inf.labsimulacoes.ia;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import br.ufg.inf.labsimulacoes.ia.MensagemDaConversa.Autor;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Validação e normalização do que chega pela porta do adaptador. */
class TiposDaPortaTest {

    static CenarioDaConversa cenario() {
        return new CenarioDaConversa("O voo do 14-bis", "Santos Dumont", null, null,
                null, null, null, null, null, null, null);
    }

    @Test
    void cenarioLimpaTextosEListas() {
        var cenario = new CenarioDaConversa(" O voo do 14-bis ", " Santos Dumont ", "  ", " Paris, 1906 ",
                Arrays.asList(" Explicar o voo ", null, " "), null, List.of("Museu"), " História ", 8,
                List.of("EF08HI03"), "  ");

        assertThat(cenario.titulo()).isEqualTo("O voo do 14-bis");
        assertThat(cenario.personagem()).isEqualTo("Santos Dumont");
        assertThat(cenario.papelDaIa()).isNull();
        assertThat(cenario.contexto()).isEqualTo("Paris, 1906");
        assertThat(cenario.objetivos()).containsExactly("Explicar o voo");
        assertThat(cenario.limitesDeAssunto()).isEmpty();
        assertThat(cenario.componente()).isEqualTo("História");
        assertThat(cenario.faixaEtaria()).isNull();
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "  "})
    void cenarioExigeTituloEPersonagem(String vazio) {
        assertThatThrownBy(() -> new CenarioDaConversa(vazio, "Santos Dumont", null, null, null, null, null, null,
                        null, null, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("título");
        assertThatThrownBy(() -> new CenarioDaConversa("O voo", vazio, null, null, null, null, null, null,
                        null, null, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("personagem");
    }

    @Test
    void mensagemExigeAutorETexto() {
        assertThat(new MensagemDaConversa(Autor.TURMA, " Oi! ").texto()).isEqualTo("Oi!");
        assertThatThrownBy(() -> new MensagemDaConversa(null, "Oi"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("autor");
        assertThatThrownBy(() -> new MensagemDaConversa(Autor.PERSONAGEM, " "))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("texto");
    }

    /** RNF-13: o construtor de antes deixa a finalidade de fora; a referência só vem com ela. */
    @Test
    void pedidoDeFalaLevaAFinalidadeEAReferenciaDoConsumo() {
        var semFinalidade = new PedidoDeFala(cenario(), List.of(), "Oi");
        var daSessao = new PedidoDeFala(cenario(), List.of(), "Oi", FinalidadeDoConsumo.FALA_EM_SALA, 7L);

        assertThat(semFinalidade.finalidade()).isNull();
        assertThat(semFinalidade.referenciaId()).isNull();
        assertThat(daSessao.finalidade()).isEqualTo(FinalidadeDoConsumo.FALA_EM_SALA);
        assertThat(daSessao.referenciaId()).isEqualTo(7L);
        assertThat(new PedidoDeFala(cenario(), List.of(), "Oi", FinalidadeDoConsumo.SUGESTAO, null).referenciaId())
                .isNull();
        assertThatThrownBy(() -> new PedidoDeFala(cenario(), List.of(), "Oi", null, 7L))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("finalidade");
    }

    @Test
    void pedidoDeFalaCopiaOHistoricoEExigeCenarioEPergunta() {
        List<MensagemDaConversa> historico = new ArrayList<>(List.of(new MensagemDaConversa(Autor.TURMA, "Oi")));
        var pedido = new PedidoDeFala(cenario(), historico, " Quem é você? ");
        historico.clear();

        assertThat(pedido.historico()).hasSize(1);
        assertThat(pedido.pergunta()).isEqualTo("Quem é você?");
        assertThat(new PedidoDeFala(cenario(), null, "Oi").historico()).isEmpty();
        assertThatThrownBy(() -> new PedidoDeFala(null, List.of(), "Oi"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("cenário");
        assertThatThrownBy(() -> new PedidoDeFala(cenario(), List.of(), " "))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("pergunta");
    }

    @Test
    void respostaSemTextoViraVazia() {
        assertThat(new RespostaDoPersonagem(null, 1).texto()).isEmpty();
        assertThat(new RespostaDoPersonagem(" Olá. ", 1).texto()).isEqualTo("Olá.");
    }

    @Test
    void pedidoDeSugestaoExigeTema() {
        var pedido = new PedidoDeSugestao(" Voo do 14-bis ", " ", "EF", 8, null);

        assertThat(pedido.tema()).isEqualTo("Voo do 14-bis");
        assertThat(pedido.componente()).isNull();
        assertThat(pedido.habilidades()).isEmpty();
        assertThatThrownBy(() -> new PedidoDeSugestao(null, "História", "EF", 8, List.of()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("tema");
    }

    @Test
    void pedidoDeQuizLimpaOsCamposDoRascunho() {
        var pedido = new PedidoDeQuiz(" Voo ", " ", null, "História", 8, List.of(" Explicar ", " "),
                List.of(" EF08HI03 "), null);

        assertThat(pedido.titulo()).isEqualTo("Voo");
        assertThat(pedido.personagem()).isNull();
        assertThat(pedido.objetivos()).containsExactly("Explicar");
        assertThat(pedido.habilidades()).containsExactly("EF08HI03");
        assertThat(pedido.fontes()).isEmpty();
    }

    /** RN-13: as fontes são citações, com números que o bloqueio confundiria com telefone ou CPF. */
    @Test
    void textoParaConferirTemOTextoLivreSemAsFontes() {
        var pedido = new PedidoDeQuiz("Voo", "Santos Dumont", null, "História", 8, List.of("Explicar", "Comparar"),
                List.of("EF08HI03"), List.of("ISBN 8535902775"));

        assertThat(pedido.textoParaConferir()).isEqualTo("Voo\nSantos Dumont\nExplicar\nComparar");
    }

    /** RN-26: cada questão avalia uma habilidade do cenário, então sem nenhuma não há quiz a sugerir. */
    @Test
    void pedidoDeQuizExigeTituloEHabilidade() {
        assertThatThrownBy(() -> new PedidoDeQuiz(" ", null, null, null, null, null, List.of("EF08HI03"), null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("título");
        assertThatThrownBy(() -> new PedidoDeQuiz("Voo", null, null, null, null, null, List.of(" "), null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("habilidade");
    }

    @Test
    void roteiroSugeridoAceitaCamposVazios() {
        var roteiro = new RoteiroSugerido(" ", null, null, null, null, null, null, List.of(" Por quê? "), null, 20);

        assertThat(roteiro.titulo()).isNull();
        assertThat(roteiro.objetivos()).isEmpty();
        assertThat(roteiro.perguntasDisparadoras()).containsExactly("Por quê?");
    }

    /** A posição da correta conta a partir da lista que a IA mandou, então uma alternativa nula não some. */
    @Test
    void questaoSugeridaMantemAPosicaoDasAlternativas() {
        var questao = new QuestaoSugerida(" Onde? ", " ", Arrays.asList(" Paris ", null, "Rio", "Lisboa"), 2);

        assertThat(questao.enunciado()).isEqualTo("Onde?");
        assertThat(questao.habilidade()).isNull();
        assertThat(questao.alternativas()).containsExactly("Paris", "", "Rio", "Lisboa");
        assertThat(new QuestaoSugerida(null, null, null, null).alternativas()).isEmpty();
    }

    @Test
    void quizSugeridoSemQuestoesFicaVazio() {
        assertThat(new QuizSugerido(null).questoes()).isEmpty();
        assertThat(new QuizSugerido(Arrays.asList(null, new QuestaoSugerida("Onde?", null, null, 0)))
                        .questoes())
                .hasSize(1);
    }

    @Test
    void sugestaoDeQuizExigeOQuiz() {
        assertThatThrownBy(() -> new SugestaoDeQuiz(null, 1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("quiz");
    }

    @Test
    void sugestaoExigeRoteiro() {
        assertThatThrownBy(() -> new SugestaoDeCenario(null, 1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("roteiro");
    }

    @Test
    void moderacaoAprovadaNaoTemCategorias() {
        assertThat(ResultadoDaModeracao.aprovado()).isEqualTo(new ResultadoDaModeracao(false, List.of()));
        assertThat(new ResultadoDaModeracao(true, null).categorias()).isEmpty();
    }
}
