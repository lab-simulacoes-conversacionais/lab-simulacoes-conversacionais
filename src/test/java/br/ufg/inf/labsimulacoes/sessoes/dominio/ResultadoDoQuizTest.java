package br.ufg.inf.labsimulacoes.sessoes.dominio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** RF-28, RN-27: só a contagem por alternativa e os presentes, e nenhuma questão com mais respostas que gente. */
class ResultadoDoQuizTest {

    @Test
    void guardaAsQuestoesEmOrdem() {
        var resultado = new ResultadoDoQuiz(25, List.of(respostas(3, 1, 1, 1, 1), respostas(1, 20, 2, 1, 0)));

        assertThat(resultado.questoes()).extracting(RespostasDaQuestao::questao).containsExactly(1, 3);
        assertThat(resultado.daQuestao(1)).map(RespostasDaQuestao::total).contains(23L);
        assertThat(resultado.daQuestao(2)).isEmpty();
    }

    /** RN-27: a soma igual aos presentes é o caso em que todos responderam. */
    @Test
    void somaIgualAosPresentesEAceita() {
        assertThatCode(() -> new ResultadoDoQuiz(10, List.of(respostas(1, 4, 3, 2, 1)))).doesNotThrowAnyException();
    }

    /** Critério de aceite: a soma das respostas de uma questão não passa do número de presentes. */
    @Test
    void somaAlemDosPresentesERecusadaApontandoAQuestao() {
        assertThatThrownBy(() -> new ResultadoDoQuiz(10, List.of(respostas(1, 4, 3, 2, 1), respostas(2, 5, 5, 1, 0))))
                .isInstanceOfSatisfying(RespostasAlemDosPresentes.class,
                        recusa -> assertThat(recusa.questao()).isEqualTo(2))
                .hasMessage("A questão 2 tem 11 respostas, mais que os 10 presentes (RN-27)");
    }

    /** Uma contagem enorme não dá a volta no int para passar pelo RN-27. */
    @Test
    void contagemEnormeNaoEscapaDoLimiteDosPresentes() {
        assertThatThrownBy(() -> new ResultadoDoQuiz(25, List.of(respostas(1, Integer.MAX_VALUE, 1, 0, 0))))
                .isInstanceOf(RespostasAlemDosPresentes.class)
                .hasMessageContaining("2147483648 respostas");
    }

    @Test
    void questaoSemContagemNaListaERecusada() {
        assertThatThrownBy(() -> new ResultadoDoQuiz(10, Arrays.asList(respostas(1, 1, 0, 0, 0), null)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("sem contagem");
    }

    /** Quem não respondeu não entra em nenhuma alternativa. */
    @Test
    void somaMenorQueOsPresentesEAceita() {
        assertThat(new ResultadoDoQuiz(30, List.of(respostas(1, 0, 0, 0, 0))).daQuestao(1))
                .map(RespostasDaQuestao::total).contains(0L);
    }

    @ParameterizedTest
    @ValueSource(ints = {0, -1})
    void precisaDeAlguemPresente(int presentes) {
        assertThatThrownBy(() -> new ResultadoDoQuiz(presentes, List.of(respostas(1, 0, 0, 0, 0))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("presentes");
    }

    @Test
    void precisaDeAoMenosUmaQuestao() {
        assertThatThrownBy(() -> new ResultadoDoQuiz(10, List.of()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("ao menos uma questão");
        assertThatThrownBy(() -> new ResultadoDoQuiz(10, null)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void questaoRepetidaERecusada() {
        assertThatThrownBy(() -> new ResultadoDoQuiz(10, List.of(respostas(2, 1, 0, 0, 0), respostas(2, 0, 1, 0, 0))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("A questão 2 foi informada mais de uma vez");
    }

    @Test
    void naoMudaQuandoAListaOriginalMuda() {
        var questoes = new ArrayList<>(List.of(respostas(1, 1, 0, 0, 0)));
        var resultado = new ResultadoDoQuiz(10, questoes);

        questoes.clear();

        assertThat(resultado.questoes()).hasSize(1);
    }

    // --------------------------------------------------------------------------------------------
    // Conferência com o quiz da versão
    // --------------------------------------------------------------------------------------------

    @Test
    void questoesDoQuizSaoAceitas() {
        var resultado = new ResultadoDoQuiz(10, List.of(respostas(1, 1, 0, 0, 0), respostas(3, 1, 0, 0, 0)));

        assertThatCode(() -> resultado.conferirCom(3)).doesNotThrowAnyException();
    }

    @Test
    void questaoQueNaoExisteNoQuizERecusada() {
        var resultado = new ResultadoDoQuiz(10, List.of(respostas(1, 1, 0, 0, 0), respostas(4, 1, 0, 0, 0)));

        assertThatThrownBy(() -> resultado.conferirCom(3))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("O quiz desta sessão tem 3 questões, e não existe a questão 4");
    }

    // --------------------------------------------------------------------------------------------
    // Contagem de uma questão
    // --------------------------------------------------------------------------------------------

    @ParameterizedTest
    @ValueSource(ints = {0, -2})
    void questaoComecaEmUm(int questao) {
        assertThatThrownBy(() -> respostas(questao, 0, 0, 0, 0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("a partir de 1");
    }

    @Test
    void contaAsQuatroAlternativas() {
        assertThatThrownBy(() -> new RespostasDaQuestao(1, List.of(1, 2, 3)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("4 alternativas");
        assertThatThrownBy(() -> new RespostasDaQuestao(1, List.of(1, 2, 3, 4, 5)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new RespostasDaQuestao(1, null)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void contagemQueFaltaPedeZero() {
        assertThatThrownBy(() -> new RespostasDaQuestao(1, Arrays.asList(1, null, 0, 0)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("use 0");
    }

    @Test
    void contagemNegativaERecusada() {
        assertThatThrownBy(() -> respostas(1, 1, -1, 0, 0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("negativa");
    }

    private static RespostasDaQuestao respostas(int questao, Integer... porAlternativa) {
        return new RespostasDaQuestao(questao, Arrays.asList(porAlternativa));
    }
}
