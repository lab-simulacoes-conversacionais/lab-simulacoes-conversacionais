package br.ufg.inf.labsimulacoes.metricas.dominio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import br.ufg.inf.labsimulacoes.metricas.dominio.ComparacaoComAulaExpositiva.LadoDaComparacao;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** RN-30: a comparação entre simulação e aula expositiva, sem banco nem Spring. */
class ComparacaoComAulaExpositivaTest {

    private static final Instant FIM = Instant.parse("2026-11-30T15:00:00Z");
    private static final Map<Long, String> SERIES = Map.of(1L, "8º ano", 2L, " 8º  Ano ", 3L, "9º ano", 4L, " ");

    @Test
    void grupoDaMesmaVersaoESerieComOsDoisLados() {
        List<SessaoMedida> sessoes = List.of(
                sessao(1, 20, 1L, TipoDaSessao.SIMULACAO, 5, new QuizDaSessao(20, 2, 40, 36)),
                sessao(2, 20, 2L, TipoDaSessao.SIMULACAO, 3, new QuizDaSessao(25, 2, 50, 30)),
                sessao(3, 20, 1L, TipoDaSessao.CONTROLE, 2, new QuizDaSessao(30, 2, 60, 30)));

        List<ComparacaoComAulaExpositiva> comparacoes = ComparacaoComAulaExpositiva.disponiveis(sessoes, SERIES);

        assertThat(comparacoes).hasSize(1);
        ComparacaoComAulaExpositiva grupo = comparacoes.getFirst();
        assertThat(grupo.versaoId()).isEqualTo(20);
        assertThat(grupo.anoSerie()).isEqualTo("8º ano");
        assertThat(grupo.simulacao().sessoes()).isEqualTo(2);
        assertThat(grupo.simulacao().quiz()).isEqualTo(new DesempenhoNoQuiz(2, 45, 90, 66));
        assertThat(grupo.simulacao().engajamento().media().valor()).contains(new BigDecimal("4.0000"));
        assertThat(grupo.controle().sessoes()).isEqualTo(1);
        assertThat(grupo.controle().quiz().taxaDeAcerto().valor()).contains(new BigDecimal("0.5000"));
    }

    /** Sem um dos lados, a comparação não aparece. */
    @Test
    void semUmDosLadosNaoHaComparacao() {
        List<SessaoMedida> soSimulacao = List.of(
                sessao(1, 20, 1L, TipoDaSessao.SIMULACAO, 5, new QuizDaSessao(20, 1, 20, 10)),
                sessao(2, 21, 1L, TipoDaSessao.CONTROLE, 4, new QuizDaSessao(20, 1, 20, 10)),
                sessao(3, 20, 3L, TipoDaSessao.CONTROLE, 4, new QuizDaSessao(20, 1, 20, 10)));

        assertThat(ComparacaoComAulaExpositiva.disponiveis(soSimulacao, SERIES)).isEmpty();
        assertThat(ComparacaoComAulaExpositiva.disponiveis(List.of(), SERIES)).isEmpty();
    }

    /** RN-28 e RF-28: sem nota ou sem quiz, a sessão não entra, e o lado pode sumir com ela. */
    @Test
    void sessaoSemNotaOuSemQuizNaoEntra() {
        List<SessaoMedida> sessoes = List.of(
                sessao(1, 20, 1L, TipoDaSessao.SIMULACAO, 5, new QuizDaSessao(20, 1, 20, 10)),
                sessao(2, 20, 1L, TipoDaSessao.CONTROLE, null, new QuizDaSessao(20, 1, 20, 10)),
                sessao(3, 20, 1L, TipoDaSessao.CONTROLE, 4, null),
                sessao(4, 20, 4L, TipoDaSessao.CONTROLE, 4, new QuizDaSessao(20, 1, 20, 10)),
                sessao(5, 20, 9L, TipoDaSessao.CONTROLE, 4, new QuizDaSessao(20, 1, 20, 10)));

        assertThat(ComparacaoComAulaExpositiva.disponiveis(sessoes, SERIES)).isEmpty();
    }

    @Test
    void gruposEmOrdemDeVersaoEDeSerie() {
        List<SessaoMedida> sessoes = List.of(
                sessao(1, 21, 1L, TipoDaSessao.SIMULACAO, 5, new QuizDaSessao(20, 1, 20, 10)),
                sessao(2, 21, 1L, TipoDaSessao.CONTROLE, 4, new QuizDaSessao(20, 1, 20, 10)),
                sessao(3, 20, 3L, TipoDaSessao.SIMULACAO, 5, new QuizDaSessao(20, 1, 20, 10)),
                sessao(4, 20, 3L, TipoDaSessao.CONTROLE, 4, new QuizDaSessao(20, 1, 20, 10)),
                sessao(5, 20, 1L, TipoDaSessao.SIMULACAO, 5, new QuizDaSessao(20, 1, 20, 10)),
                sessao(6, 20, 2L, TipoDaSessao.CONTROLE, 4, new QuizDaSessao(20, 1, 20, 10)));

        assertThat(ComparacaoComAulaExpositiva.disponiveis(sessoes, SERIES))
                .extracting(ComparacaoComAulaExpositiva::versaoId, ComparacaoComAulaExpositiva::anoSerie)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple(20L, "8º ano"),
                        org.assertj.core.groups.Tuple.tuple(20L, "9º ano"),
                        org.assertj.core.groups.Tuple.tuple(21L, "8º ano"));
    }

    @Test
    void ladoSemSessaoERecusado() {
        assertThatThrownBy(() -> new LadoDaComparacao(0, Engajamento.vazio(), DesempenhoNoQuiz.vazio()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static SessaoMedida sessao(
            long id, long versaoId, long turmaId, TipoDaSessao tipo, Integer engajamento, QuizDaSessao quiz) {
        return new SessaoMedida(id, versaoId, 200, turmaId, tipo, engajamento, null, quiz, FIM);
    }
}
