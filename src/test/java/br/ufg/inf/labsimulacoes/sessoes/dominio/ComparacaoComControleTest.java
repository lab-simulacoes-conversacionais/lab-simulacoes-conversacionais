package br.ufg.inf.labsimulacoes.sessoes.dominio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Comparação entre simulação e aula expositiva (RN-30), sem banco nem tela. */
class ComparacaoComControleTest {

    private static final long VERSAO = 7;
    private static final long OUTRA_VERSAO = 8;
    private static final long TURMA_A = 1;
    private static final long TURMA_B = 2;
    private static final long TURMA_DO_9 = 3;
    private static final Map<Long, String> SERIES = Map.of(TURMA_A, "8º ano", TURMA_B, "8º ano", TURMA_DO_9, "9º ano");

    /** RN-30: uma sessão de cada tipo, com o mesmo quiz e na mesma série, já bastam. */
    @Test
    void comparacaoApareceComUmaSessaoDeCadaTipo() {
        List<ComparacaoComControle> comparacoes = ComparacaoComControle.disponiveis(
                List.of(simulacao(10, VERSAO, TURMA_A), controle(11, VERSAO, TURMA_B)), SERIES);

        assertThat(comparacoes).containsExactly(new ComparacaoComControle(VERSAO, "8º ano", List.of(10L), List.of(11L)));
    }

    /** RN-30: só com simulações, ou só com aulas expositivas, não há o que comparar. */
    @Test
    void comparacaoNaoApareceSemUmDosTipos() {
        assertThat(ComparacaoComControle.disponiveis(
                        List.of(simulacao(10, VERSAO, TURMA_A), simulacao(12, VERSAO, TURMA_B)), SERIES))
                .isEmpty();
        assertThat(ComparacaoComControle.disponiveis(
                        List.of(controle(11, VERSAO, TURMA_A), controle(13, VERSAO, TURMA_B)), SERIES))
                .isEmpty();
        assertThat(ComparacaoComControle.disponiveis(List.of(), SERIES)).isEmpty();
    }

    /** RN-30: com quizzes diferentes, uma simulação e uma aula expositiva não se comparam. */
    @Test
    void comparacaoNaoApareceComQuizDiferente() {
        assertThat(ComparacaoComControle.disponiveis(
                        List.of(simulacao(10, VERSAO, TURMA_A), controle(11, OUTRA_VERSAO, TURMA_B)), SERIES))
                .isEmpty();
    }

    /** RN-30: a aula expositiva é na mesma série da simulação. */
    @Test
    void comparacaoNaoApareceEmSeriesDiferentes() {
        assertThat(ComparacaoComControle.disponiveis(
                        List.of(simulacao(10, VERSAO, TURMA_A), controle(11, VERSAO, TURMA_DO_9)), SERIES))
                .isEmpty();
    }

    /** A série é digitada no cadastro da turma: maiúsculas e espaços não separam a mesma série. */
    @Test
    void serieEComparadaSemDiferenciarMaiusculasNemEspacos() {
        Map<Long, String> series = Map.of(TURMA_A, " 8º  ano", TURMA_B, "8º Ano ");

        assertThat(ComparacaoComControle.disponiveis(
                        List.of(simulacao(10, VERSAO, TURMA_A), controle(11, VERSAO, TURMA_B)), series))
                .singleElement()
                .satisfies(comparacao -> assertThat(comparacao.anoSerie()).isEqualTo("8º  ano"));
    }

    /** RN-28: a sessão sem a nota da participação fica fora das métricas, e da comparação também. */
    @Test
    void sessaoSemNotaNaoEntraNaComparacao() {
        var semNota = new SessaoComparavel(11, VERSAO, TURMA_B, TipoDaSessao.CONTROLE, false, true);

        assertThat(semNota.entraNaComparacao()).isFalse();
        assertThat(ComparacaoComControle.disponiveis(List.of(simulacao(10, VERSAO, TURMA_A), semNota), SERIES))
                .isEmpty();
    }

    /** RF-28: sem a contagem do quiz registrada, a sessão não tem desempenho para comparar. */
    @Test
    void sessaoSemQuizRegistradoNaoEntraNaComparacao() {
        var semQuiz = new SessaoComparavel(10, VERSAO, TURMA_A, TipoDaSessao.SIMULACAO, true, false);

        assertThat(semQuiz.entraNaComparacao()).isFalse();
        assertThat(ComparacaoComControle.disponiveis(List.of(semQuiz, controle(11, VERSAO, TURMA_B)), SERIES))
                .isEmpty();
    }

    @Test
    void sessaoDeTurmaQueNaoExisteMaisFicaDeFora() {
        assertThat(ComparacaoComControle.disponiveis(
                        List.of(simulacao(10, VERSAO, TURMA_A), controle(11, VERSAO, 99)), SERIES))
                .isEmpty();
    }

    /** Cada versão e série forma um grupo; só os que têm os dois tipos aparecem, em ordem de versão e série. */
    @Test
    void agrupaPorVersaoESerieEOrdenaAsSessoes() {
        List<ComparacaoComControle> comparacoes = ComparacaoComControle.disponiveis(
                List.of(
                        controle(21, OUTRA_VERSAO, TURMA_A),
                        simulacao(14, VERSAO, TURMA_B),
                        simulacao(20, OUTRA_VERSAO, TURMA_B),
                        controle(13, VERSAO, TURMA_A),
                        simulacao(10, VERSAO, TURMA_A),
                        simulacao(30, VERSAO, TURMA_DO_9)),
                SERIES);

        assertThat(comparacoes).containsExactly(
                new ComparacaoComControle(VERSAO, "8º ano", List.of(10L, 14L), List.of(13L)),
                new ComparacaoComControle(OUTRA_VERSAO, "8º ano", List.of(20L), List.of(21L)));
    }

    @Test
    void comparacaoSemUmDosTiposERecusada() {
        assertThatThrownBy(() -> new ComparacaoComControle(VERSAO, "8º ano", List.of(10L), List.of()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("RN-30");
        assertThatThrownBy(() -> new ComparacaoComControle(VERSAO, "8º ano", List.of(), List.of(11L)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static SessaoComparavel simulacao(long id, long versaoId, long turmaId) {
        return new SessaoComparavel(id, versaoId, turmaId, TipoDaSessao.SIMULACAO, true, true);
    }

    private static SessaoComparavel controle(long id, long versaoId, long turmaId) {
        return new SessaoComparavel(id, versaoId, turmaId, TipoDaSessao.CONTROLE, true, true);
    }
}
