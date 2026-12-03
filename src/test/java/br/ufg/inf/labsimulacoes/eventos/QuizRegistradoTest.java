package br.ufg.inf.labsimulacoes.eventos;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import br.ufg.inf.labsimulacoes.eventos.QuizRegistrado.Questao;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.RecordComponent;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** O resultado do quiz registrado (RF-28, RF-31): só ids, números, datas e o tipo, nos limites do RN-27. */
class QuizRegistradoTest {

    private static final Instant MOMENTO = Instant.parse("2026-11-30T15:00:00Z");

    /**
     * RNF-01, RN-27 e RN-31: nenhum texto, nenhum estudante e nenhum professor; nem a alternativa escolhida, só a
     * contagem. Um campo novo de outro tipo, ou com outro nome, faz este teste falhar e pede uma decisão.
     */
    @Test
    void soLevaIdsNumerosDatasEOTipo() {
        Set<Class<?>> permitidos =
                Set.of(long.class, int.class, Instant.class, SessaoEncerrada.Tipo.class, List.class);
        RecordComponent[] componentes = QuizRegistrado.class.getRecordComponents();

        assertThat(Arrays.stream(componentes).map(RecordComponent::getType))
                .allMatch(permitidos::contains, "id, número, data, o tipo ou a lista das questões");
        assertThat(Arrays.stream(componentes).map(RecordComponent::getName))
                .containsExactly("sessaoId", "versaoId", "turmaId", "tipo", "presentes", "questoes", "registradoEm");
        RecordComponent questoes = componentes[5];
        assertThat(((ParameterizedType) questoes.getGenericType()).getActualTypeArguments()).containsExactly(Questao.class);
        assertThat(Arrays.stream(Questao.class.getRecordComponents()).map(RecordComponent::getType))
                .containsOnly(int.class);
        assertThat(Arrays.stream(Questao.class.getRecordComponents()).map(RecordComponent::getName))
                .containsExactly("questao", "respostas", "acertos");
    }

    @Test
    void quizValidoEAceitoEAListaEhImutavel() {
        QuizRegistrado quiz = quiz(25, new Questao(1, 25, 18), new Questao(3, 20, 10));

        assertThat(quiz.questoes()).hasSize(2);
        assertThatThrownBy(() -> quiz.questoes().add(new Questao(2, 1, 1)))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatCode(() -> quiz(1, new Questao(1, 0, 0))).doesNotThrowAnyException();
    }

    @Test
    void presentesEQuestoesSaoObrigatorios() {
        assertThatThrownBy(() -> quiz(0, new Questao(1, 0, 0))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> quiz(10)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new QuizRegistrado(1, 2, 3, SessaoEncerrada.Tipo.SIMULACAO, 10, null, MOMENTO))
                .isInstanceOf(IllegalArgumentException.class);
    }

    /** RN-27, por questão: as respostas de uma questão não passam dos presentes. */
    @Test
    void respostasDeUmaQuestaoNaoPassamDosPresentes() {
        assertThatCode(() -> quiz(20, new Questao(1, 20, 5))).doesNotThrowAnyException();
        assertThatThrownBy(() -> quiz(20, new Questao(1, 21, 5)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("RN-27");
    }

    @Test
    void questaoRepetidaERecusada() {
        assertThatThrownBy(() -> quiz(20, new Questao(1, 5, 5), new Questao(1, 6, 0)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("mais de uma vez");
    }

    @Test
    void acertosVaoDeZeroAsRespostas() {
        assertThatThrownBy(() -> new Questao(1, 5, 6)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Questao(1, 5, -1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Questao(1, -1, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Questao(0, 1, 1)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void tipoEMomentoSaoObrigatorios() {
        List<Questao> questoes = List.of(new Questao(1, 1, 1));
        assertThatThrownBy(() -> new QuizRegistrado(1, 2, 3, null, 10, questoes, MOMENTO))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new QuizRegistrado(1, 2, 3, SessaoEncerrada.Tipo.CONTROLE, 10, questoes, null))
                .isInstanceOf(NullPointerException.class);
    }

    private static QuizRegistrado quiz(int presentes, Questao... questoes) {
        return new QuizRegistrado(1, 2, 3, SessaoEncerrada.Tipo.SIMULACAO, presentes, List.of(questoes), MOMENTO);
    }
}
