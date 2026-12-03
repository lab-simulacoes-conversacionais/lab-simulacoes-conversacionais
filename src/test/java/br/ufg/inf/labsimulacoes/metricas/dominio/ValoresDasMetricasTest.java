package br.ufg.inf.labsimulacoes.metricas.dominio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import br.ufg.inf.labsimulacoes.metricas.dominio.SinalizacaoMedida.Gravidade;
import br.ufg.inf.labsimulacoes.metricas.dominio.SinalizacaoMedida.Situacao;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Os valores das métricas (RF-31) e as suas recusas, sem banco nem Spring. */
class ValoresDasMetricasTest {

    private static final ZoneId FUSO = ZoneId.of("America/Sao_Paulo");
    private static final Instant FIM = Instant.parse("2026-11-30T15:00:00Z");

    // ---------------------------------------------------------------------------------------------
    // Razão
    // ---------------------------------------------------------------------------------------------

    @Test
    void razaoArredondaParaOParMaisProximoComQuatroCasas() {
        assertThat(new Razao(1, 3).valor()).contains(new BigDecimal("0.3333"));
        assertThat(new Razao(2, 3).valor()).contains(new BigDecimal("0.6667"));
        assertThat(new Razao(1, 8).valor()).contains(new BigDecimal("0.1250"));
        // 0,00005 fica no par: 0,0000, e não 0,0001.
        assertThat(new Razao(1, 20_000).valor()).contains(new BigDecimal("0.0000"));
        assertThat(new Razao(0, 5).valor()).contains(new BigDecimal("0.0000"));
    }

    /** Sem base, o indicador não existe: não vale zero nem infinito. */
    @Test
    void razaoSemDenominadorNaoTemValor() {
        assertThat(new Razao(0, 0).valor()).isEmpty();
        assertThat(new Razao(3, 0).valor()).isEmpty();
    }

    @Test
    void razaoRecusaTermoNegativo() {
        assertThatThrownBy(() -> new Razao(-1, 2)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Razao(1, -2)).isInstanceOf(IllegalArgumentException.class);
    }

    // ---------------------------------------------------------------------------------------------
    // Sessão, contadores e quiz
    // ---------------------------------------------------------------------------------------------

    @ParameterizedTest
    @ValueSource(ints = {0, 6, -1})
    void engajamentoForaDeUmACincoERecusado(int engajamento) {
        assertThatThrownBy(() -> sessao(engajamento))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("de 1 a 5");
    }

    @Test
    void sessaoSemNotaSemContadoresESemQuizEValida() {
        SessaoMedida sessao = new SessaoMedida(1, 2, 3, 4, TipoDaSessao.SIMULACAO, null, null, null, FIM);

        assertThat(sessao.contadoresRegistrados()).isEmpty();
        assertThat(sessao.quizRegistrado()).isEmpty();
    }

    @Test
    void sessaoExigeTipoEEncerramento() {
        assertThatThrownBy(() -> new SessaoMedida(1, 2, 3, 4, null, 3, null, null, FIM))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new SessaoMedida(1, 2, 3, 4, TipoDaSessao.SIMULACAO, 3, null, null, null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void contadoresNegativosSaoRecusados() {
        assertThatThrownBy(() -> new ContadoresDaSessao(-1, 0, 0, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ContadoresDaSessao(0, -1, 0, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ContadoresDaSessao(0, 0, -1, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ContadoresDaSessao(0, 0, 0, -1)).isInstanceOf(IllegalArgumentException.class);
    }

    /** RN-27: cada questão tem no máximo uma resposta por presente, e os acertos não passam das respostas. */
    @Test
    void quizRecusaValoresImpossiveis() {
        assertThatCode(() -> new QuizDaSessao(10, 3, 30, 30)).doesNotThrowAnyException();
        assertThatCode(() -> new QuizDaSessao(10, 3, 0, 0)).doesNotThrowAnyException();
        assertThatThrownBy(() -> new QuizDaSessao(0, 3, 0, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new QuizDaSessao(10, 0, 0, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new QuizDaSessao(10, 3, 31, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new QuizDaSessao(10, 3, 5, 6)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new QuizDaSessao(10, 3, -1, 0)).isInstanceOf(IllegalArgumentException.class);
    }

    // ---------------------------------------------------------------------------------------------
    // Sinalização (RN-29)
    // ---------------------------------------------------------------------------------------------

    /** RN-29: só a confirmada com gravidade final moderada ou grave conta; a percebida não entra aqui. */
    @Test
    void soAConfirmadaModeradaOuGraveContaNaTaxa() {
        assertThat(sinalizacao(Situacao.CONFIRMADA, Gravidade.GRAVE).contaNaTaxaDeErros()).isTrue();
        assertThat(sinalizacao(Situacao.CONFIRMADA, Gravidade.MODERADA).contaNaTaxaDeErros()).isTrue();
        assertThat(sinalizacao(Situacao.CONFIRMADA, Gravidade.LEVE).contaNaTaxaDeErros()).isFalse();
        assertThat(sinalizacao(Situacao.DESCARTADA, null).contaNaTaxaDeErros()).isFalse();
        assertThat(sinalizacao(Situacao.PENDENTE, null).contaNaTaxaDeErros()).isFalse();
        assertThat(sinalizacao(Situacao.PENDENTE, null).pendente()).isTrue();
        assertThat(sinalizacao(Situacao.CONFIRMADA, Gravidade.GRAVE).pendente()).isFalse();
    }

    @Test
    void soAConfirmadaTemGravidadeFinal() {
        assertThatThrownBy(() -> sinalizacao(Situacao.CONFIRMADA, null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> sinalizacao(Situacao.DESCARTADA, Gravidade.GRAVE))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> sinalizacao(Situacao.PENDENTE, Gravidade.LEVE))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new SinalizacaoMedida(1, 2L, 3, null, null)).isInstanceOf(NullPointerException.class);
    }

    /** Só a sinalização com a sessão conhecida pode ter a sessão ainda não medida; o padrão é a sessão já medida. */
    @Test
    void sessaoAindaNaoMedidaPedeASessaoConhecida() {
        assertThatThrownBy(() -> new SinalizacaoMedida(1, null, 3, Situacao.PENDENTE, null, true))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(new SinalizacaoMedida(1, 2L, 3, Situacao.PENDENTE, null, true).sessaoAindaNaoMedida()).isTrue();
        assertThat(new SinalizacaoMedida(1, 2L, 3, Situacao.PENDENTE, null).sessaoAindaNaoMedida()).isFalse();
    }

    /** A triagem confirma ou descarta, e só a confirmada tem gravidade final (RF-24, RN-22). */
    @Test
    void triagemNuncaEPendenteESoAConfirmadaTemGravidade() {
        assertThatCode(() -> new TriagemDaSinalizacao(1, 2, Situacao.CONFIRMADA, Gravidade.LEVE, FIM))
                .doesNotThrowAnyException();
        assertThatCode(() -> new TriagemDaSinalizacao(1, 2, Situacao.DESCARTADA, null, FIM))
                .doesNotThrowAnyException();
        assertThatThrownBy(() -> new TriagemDaSinalizacao(1, 2, Situacao.PENDENTE, null, FIM))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("nunca deixa a sinalização pendente");
        assertThatThrownBy(() -> new TriagemDaSinalizacao(1, 2, Situacao.CONFIRMADA, null, FIM))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new TriagemDaSinalizacao(1, 2, Situacao.DESCARTADA, Gravidade.GRAVE, FIM))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new TriagemDaSinalizacao(1, 2, null, null, FIM))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new TriagemDaSinalizacao(1, 2, Situacao.DESCARTADA, null, null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void registroDaSinalizacaoExigeAData() {
        assertThatThrownBy(() -> new RegistroDaSinalizacao(1, 2, 3, null)).isInstanceOf(NullPointerException.class);
    }

    @Test
    void registroDoQuizExigeOResultadoEAData() {
        assertThatThrownBy(() -> new RegistroDoQuiz(1, null, FIM)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new RegistroDoQuiz(1, new QuizDaSessao(10, 1, 10, 5), null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void versaoDoCenarioExigeADataDaAprovacao() {
        assertThatThrownBy(() -> new VersaoDoCenarioMedida(1, 2, null)).isInstanceOf(NullPointerException.class);
    }

    // ---------------------------------------------------------------------------------------------
    // Indicadores
    // ---------------------------------------------------------------------------------------------

    @Test
    void engajamentoTemAsCincoNotasESomaAsSessoes() {
        assertThat(new Engajamento(3, List.of(1, 0, 1, 0, 1)).media().valor()).contains(new BigDecimal("3.0000"));
        assertThat(Engajamento.vazio().media().valor()).isEmpty();
        assertThatThrownBy(() -> new Engajamento(1, List.of(1, 0, 0, 0)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Engajamento(2, List.of(1, 0, 0, 0, 0)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Engajamento(0, List.of(1, -1, 0, 0, 0)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void usoDaAsMediasPorSessao() {
        Uso uso = new Uso(2, 7, 5, 3000, 120);

        assertThat(uso.perguntasPorSessao().valor()).contains(new BigDecimal("3.5000"));
        assertThat(uso.respostasPorSessao().valor()).contains(new BigDecimal("2.5000"));
        assertThat(uso.duracaoMediaSeg().valor()).contains(new BigDecimal("1500.0000"));
        assertThat(uso.tempoMedioEmPausaSeg().valor()).contains(new BigDecimal("60.0000"));
        assertThat(Uso.vazio().perguntasPorSessao().valor()).isEmpty();
        assertThatThrownBy(() -> new Uso(-1, 0, 0, 0, 0)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void indicadoresVaziosNaoTemValorNemAceitamNegativos() {
        assertThat(DesempenhoNoQuiz.vazio().taxaDeAcerto().valor()).isEmpty();
        assertThat(TaxaDeErros.vazia().taxa().valor()).isEmpty();
        assertThat(ForaDasMetricas.nada()).isEqualTo(new ForaDasMetricas(0, 0, 0, 0, 0, 0));
        assertThatThrownBy(() -> new DesempenhoNoQuiz(1, 10, 5, 6)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new TaxaDeErros(-1, 0, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ForaDasMetricas(0, 0, 0, 0, -1, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ForaDasMetricas(0, 0, 0, 0, 0, -1)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void cadaLadoDosIndicadoresTemOSeuTipo() {
        var simulacao = new IndicadoresDoTipo(
                TipoDaSessao.SIMULACAO, Engajamento.vazio(), Uso.vazio(), DesempenhoNoQuiz.vazio());
        var controle = new IndicadoresDoTipo(
                TipoDaSessao.CONTROLE, Engajamento.vazio(), Uso.vazio(), DesempenhoNoQuiz.vazio());

        assertThatThrownBy(() -> new Indicadores(controle, simulacao, TaxaDeErros.vazia(), ForaDasMetricas.nada()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatCode(() -> new Indicadores(simulacao, controle, TaxaDeErros.vazia(), ForaDasMetricas.nada()))
                .doesNotThrowAnyException();
    }

    // ---------------------------------------------------------------------------------------------
    // Período
    // ---------------------------------------------------------------------------------------------

    /** Os dois dias entram inteiros, no fuso da escola. */
    @Test
    void periodoIncluiOPrimeiroEOUltimoDiaNoFusoDaEscola() {
        Periodo novembro = new Periodo(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30));

        assertThat(novembro.contem(Instant.parse("2026-11-01T03:00:00Z"), FUSO)).isTrue();
        assertThat(novembro.contem(Instant.parse("2026-11-01T02:59:59Z"), FUSO)).isFalse();
        assertThat(novembro.contem(Instant.parse("2026-12-01T02:59:59Z"), FUSO)).isTrue();
        assertThat(novembro.contem(Instant.parse("2026-12-01T03:00:00Z"), FUSO)).isFalse();
        assertThat(new Periodo(LocalDate.of(2026, 11, 30), LocalDate.of(2026, 11, 30)).contem(FIM, FUSO)).isTrue();
    }

    @Test
    void periodoQueTerminaAntesDeComecarERecusado() {
        assertThatThrownBy(() -> new Periodo(LocalDate.of(2026, 11, 2), LocalDate.of(2026, 11, 1)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    // ---------------------------------------------------------------------------------------------

    private static SessaoMedida sessao(Integer engajamento) {
        return new SessaoMedida(1, 2, 3, 4, TipoDaSessao.SIMULACAO, engajamento, null, null, FIM);
    }

    private static SinalizacaoMedida sinalizacao(Situacao situacao, Gravidade gravidade) {
        return new SinalizacaoMedida(1, 2L, 3, situacao, gravidade);
    }
}
