package br.ufg.inf.labsimulacoes.metricas.dominio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import br.ufg.inf.labsimulacoes.metricas.dominio.SinalizacaoMedida.Gravidade;
import br.ufg.inf.labsimulacoes.metricas.dominio.SinalizacaoMedida.Situacao;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/** RF-31: o cálculo dos indicadores e o que fica fora deles (RN-28, RN-29), sem banco nem Spring. */
class CalculoDosIndicadoresTest {

    private static final Instant FIM = Instant.parse("2026-11-30T15:00:00Z");
    private static final ContadoresDaSessao DEZ_RESPOSTAS = new ContadoresDaSessao(12, 10, 1500, 300);

    // ---------------------------------------------------------------------------------------------
    // Vazio
    // ---------------------------------------------------------------------------------------------

    /** Período vazio: tudo zero, e nenhuma razão tem valor. */
    @Test
    void semSessoesNenhumIndicadorTemValor() {
        Indicadores indicadores = CalculoDosIndicadores.calcular(List.of(), List.of());

        assertThat(indicadores.simulacao().engajamento()).isEqualTo(Engajamento.vazio());
        assertThat(indicadores.simulacao().uso()).isEqualTo(Uso.vazio());
        assertThat(indicadores.simulacao().quiz()).isEqualTo(DesempenhoNoQuiz.vazio());
        assertThat(indicadores.controle().uso()).isEqualTo(Uso.vazio());
        assertThat(indicadores.taxaDeErros()).isEqualTo(TaxaDeErros.vazia());
        assertThat(indicadores.taxaDeErros().taxa().valor()).isEmpty();
        assertThat(indicadores.fora()).isEqualTo(ForaDasMetricas.nada());
    }

    // ---------------------------------------------------------------------------------------------
    // Engajamento, uso e quiz
    // ---------------------------------------------------------------------------------------------

    @Test
    void somaNumeradoresEDenominadoresSemMediaDeMedias() {
        var primeira = simulacao(1, 5, new ContadoresDaSessao(4, 4, 600, 0), new QuizDaSessao(10, 2, 20, 18));
        var segunda = simulacao(2, 2, new ContadoresDaSessao(10, 8, 1800, 120), new QuizDaSessao(30, 3, 90, 45));

        IndicadoresDoTipo simulacao = CalculoDosIndicadores.calcular(List.of(primeira, segunda), List.of()).simulacao();

        assertThat(simulacao.engajamento()).isEqualTo(new Engajamento(2, List.of(0, 1, 0, 0, 1)));
        assertThat(simulacao.engajamento().media().valor()).contains(new BigDecimal("3.5000"));
        assertThat(simulacao.uso()).isEqualTo(new Uso(2, 14, 12, 2400, 120));
        assertThat(simulacao.quiz()).isEqualTo(new DesempenhoNoQuiz(2, 40, 110, 63));
        // 63 / 110, e não a média de 90% e 50%.
        assertThat(simulacao.quiz().taxaDeAcerto().valor()).contains(new BigDecimal("0.5727"));
    }

    /** Simulação e aula expositiva nunca se somam: cada uma no seu lado. */
    @Test
    void simulacaoEControleFicamSeparados() {
        var simulacao = simulacao(1, 4, DEZ_RESPOSTAS, null);
        var controle = sessao(2, TipoDaSessao.CONTROLE, 2, new ContadoresDaSessao(0, 0, 2700, 0),
                new QuizDaSessao(20, 2, 40, 30));

        Indicadores indicadores = CalculoDosIndicadores.calcular(List.of(simulacao, controle), List.of());

        assertThat(indicadores.simulacao().uso()).isEqualTo(new Uso(1, 12, 10, 1500, 300));
        assertThat(indicadores.simulacao().quiz()).isEqualTo(DesempenhoNoQuiz.vazio());
        assertThat(indicadores.controle().engajamento()).isEqualTo(new Engajamento(1, List.of(0, 1, 0, 0, 0)));
        assertThat(indicadores.controle().uso()).isEqualTo(new Uso(1, 0, 0, 2700, 0));
        assertThat(indicadores.controle().quiz()).isEqualTo(new DesempenhoNoQuiz(1, 20, 40, 30));
        assertThat(indicadores.taxaDeErros().respostasDaIa()).isEqualTo(10);
    }

    /** O quiz sem nenhuma resposta não tem desempenho, mas a sessão conta com os seus presentes. */
    @Test
    void quizSemRespostasNaoTemDesempenho() {
        var sessao = simulacao(1, 3, DEZ_RESPOSTAS, new QuizDaSessao(25, 2, 0, 0));

        DesempenhoNoQuiz quiz = CalculoDosIndicadores.calcular(List.of(sessao), List.of()).simulacao().quiz();

        assertThat(quiz).isEqualTo(new DesempenhoNoQuiz(1, 25, 0, 0));
        assertThat(quiz.taxaDeAcerto().valor()).isEmpty();
    }

    // ---------------------------------------------------------------------------------------------
    // RN-28: sem nota, fora de todos os indicadores, mas contada à parte
    // ---------------------------------------------------------------------------------------------

    @Test
    void sessaoSemNotaFicaForaDeTodosOsIndicadoresEEContadaAParte() {
        var comNota = simulacao(1, 4, DEZ_RESPOSTAS, new QuizDaSessao(20, 1, 20, 10));
        var semNota = simulacao(2, null, new ContadoresDaSessao(30, 25, 2400, 600), new QuizDaSessao(30, 1, 30, 30));
        var controleSemNota = sessao(3, TipoDaSessao.CONTROLE, null, new ContadoresDaSessao(0, 0, 2700, 0),
                new QuizDaSessao(30, 1, 30, 30));
        List<SinalizacaoMedida> sinalizacoes = List.of(
                confirmada(10, 1L, Gravidade.GRAVE),
                confirmada(11, 2L, Gravidade.MODERADA),
                confirmada(12, 2L, Gravidade.GRAVE),
                confirmada(13, 2L, Gravidade.LEVE),
                pendente(14, 2L));

        Indicadores indicadores =
                CalculoDosIndicadores.calcular(List.of(comNota, semNota, controleSemNota), sinalizacoes);

        assertThat(indicadores.simulacao().engajamento().sessoes()).isEqualTo(1);
        assertThat(indicadores.simulacao().uso()).isEqualTo(new Uso(1, 12, 10, 1500, 300));
        assertThat(indicadores.simulacao().quiz()).isEqualTo(new DesempenhoNoQuiz(1, 20, 20, 10));
        assertThat(indicadores.controle().engajamento()).isEqualTo(Engajamento.vazio());
        assertThat(indicadores.controle().quiz()).isEqualTo(DesempenhoNoQuiz.vazio());
        assertThat(indicadores.taxaDeErros()).isEqualTo(new TaxaDeErros(1, 10, 0));
        assertThat(indicadores.fora()).isEqualTo(new ForaDasMetricas(2, 2, 0, 0, 0, 0));
    }

    // ---------------------------------------------------------------------------------------------
    // Sem contadores: nada é estimado
    // ---------------------------------------------------------------------------------------------

    /**
     * A sessão com nota e sem contadores entra no engajamento e no quiz, mas sai do uso e da taxa de erros, com as
     * suas confirmadas contadas à parte: sem as respostas, a taxa ficaria inflada.
     */
    @Test
    void sessaoSemContadoresSaiDoUsoEDaTaxaSemEstimar() {
        var comContadores = simulacao(1, 3, DEZ_RESPOSTAS, null);
        var semContadores = simulacao(2, 5, null, new QuizDaSessao(10, 1, 10, 9));

        Indicadores indicadores = CalculoDosIndicadores.calcular(
                List.of(comContadores, semContadores),
                List.of(confirmada(10, 2L, Gravidade.GRAVE), pendente(11, 2L)));

        assertThat(indicadores.simulacao().engajamento().sessoes()).isEqualTo(2);
        assertThat(indicadores.simulacao().quiz().sessoes()).isEqualTo(1);
        assertThat(indicadores.simulacao().uso().sessoes()).isEqualTo(1);
        assertThat(indicadores.taxaDeErros()).isEqualTo(new TaxaDeErros(0, 10, 0));
        assertThat(indicadores.fora()).isEqualTo(new ForaDasMetricas(0, 0, 1, 1, 0, 0));
    }

    /** Os motivos não se sobrepõem: sem nota vem primeiro, mesmo sem contadores (RN-28). */
    @Test
    void sessaoSemNotaESemContadoresContaSoComoSemNota() {
        var antiga = simulacao(1, null, null, null);

        ForaDasMetricas fora = CalculoDosIndicadores.calcular(
                List.of(antiga), List.of(confirmada(10, 1L, Gravidade.MODERADA))).fora();

        assertThat(fora).isEqualTo(new ForaDasMetricas(1, 1, 0, 0, 0, 0));
    }

    // ---------------------------------------------------------------------------------------------
    // Taxa de erros (RN-29)
    // ---------------------------------------------------------------------------------------------

    @Test
    void taxaContaSoConfirmadasModeradasEGravesSobreAsRespostas() {
        var primeira = simulacao(1, 4, DEZ_RESPOSTAS, null);
        var segunda = simulacao(2, 2, new ContadoresDaSessao(40, 30, 2400, 0), null);
        List<SinalizacaoMedida> sinalizacoes = List.of(
                confirmada(10, 1L, Gravidade.GRAVE),
                confirmada(11, 2L, Gravidade.MODERADA),
                confirmada(12, 2L, Gravidade.LEVE),
                descartada(13, 2L),
                pendente(14, 1L),
                pendente(15, 2L));

        TaxaDeErros taxa = CalculoDosIndicadores.calcular(List.of(primeira, segunda), sinalizacoes).taxaDeErros();

        assertThat(taxa).isEqualTo(new TaxaDeErros(2, 40, 2));
        assertThat(taxa.taxa().valor()).contains(new BigDecimal("0.0500"));
    }

    /**
     * D8, limitação conhecida (falha M2 da #40): a mesma resposta sinalizada por duas pessoas e confirmada nas duas
     * conta duas vezes, porque a RN-29 fala em sinalizações.
     */
    @Test
    void duasSinalizacoesConfirmadasDaMesmaRespostaContamDuasVezes() {
        var sessao = simulacao(1, 4, DEZ_RESPOSTAS, null);

        TaxaDeErros taxa = CalculoDosIndicadores.calcular(
                        List.of(sessao),
                        List.of(confirmada(10, 1L, Gravidade.GRAVE), confirmada(11, 1L, Gravidade.MODERADA)))
                .taxaDeErros();

        assertThat(taxa.confirmadas()).isEqualTo(2);
    }

    /** Versão sem respostas da IA: a taxa não existe, e não é zero. */
    @Test
    void semRespostasDaIaATaxaNaoTemValor() {
        var semRespostas = simulacao(1, 3, new ContadoresDaSessao(0, 0, 600, 0), null);

        TaxaDeErros taxa = CalculoDosIndicadores.calcular(List.of(semRespostas), List.of()).taxaDeErros();

        assertThat(taxa).isEqualTo(new TaxaDeErros(0, 0, 0));
        assertThat(taxa.taxa().valor()).isEmpty();
    }

    /** A aula expositiva não tem respostas da IA nem entra na taxa. */
    @Test
    void controleNaoEntraNaTaxa() {
        var controle = sessao(1, TipoDaSessao.CONTROLE, 3, new ContadoresDaSessao(0, 0, 2700, 0), null);

        TaxaDeErros taxa = CalculoDosIndicadores.calcular(
                List.of(controle), List.of(confirmada(10, 1L, Gravidade.GRAVE))).taxaDeErros();

        assertThat(taxa).isEqualTo(TaxaDeErros.vazia());
    }

    /**
     * A sinalização de uma sessão fora do conjunto, como uma de fora do período, não entra; a que perdeu a sessão
     * só aparece à parte, e só se contaria na taxa.
     */
    @Test
    void sinalizacaoForaDoConjuntoNaoEntraESemSessaoFicaAParte() {
        var sessao = simulacao(1, 4, DEZ_RESPOSTAS, null);

        Indicadores indicadores = CalculoDosIndicadores.calcular(
                List.of(sessao),
                List.of(
                        confirmada(10, 99L, Gravidade.GRAVE),
                        confirmada(11, null, Gravidade.GRAVE),
                        confirmada(12, null, Gravidade.LEVE),
                        pendente(13, null)));

        assertThat(indicadores.taxaDeErros()).isEqualTo(new TaxaDeErros(0, 10, 0));
        assertThat(indicadores.fora()).isEqualTo(new ForaDasMetricas(0, 0, 0, 0, 1, 0));
    }

    @Test
    void sessaoRepetidaERecusada() {
        var sessao = simulacao(1, 4, DEZ_RESPOSTAS, null);

        assertThatThrownBy(() -> CalculoDosIndicadores.calcular(List.of(sessao, sessao), List.of()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("duas vezes");
    }

    /**
     * A sinalização de uma sessão que ainda não chegou às métricas não entra na taxa nem some: as confirmadas,
     * moderadas e graves, aparecem à parte. A leve, a pendente e a descartada não contam, como na taxa (RN-29).
     */
    @Test
    void confirmadasDeSessoesAindaNaoMedidasAparecemAParte() {
        var medida = simulacao(1, 4, DEZ_RESPOSTAS, null);
        List<SinalizacaoMedida> sinalizacoes = List.of(
                confirmada(10, 1L, Gravidade.GRAVE),
                naoMedida(11, 2L, Situacao.CONFIRMADA, Gravidade.MODERADA),
                naoMedida(12, 2L, Situacao.CONFIRMADA, Gravidade.GRAVE),
                naoMedida(13, 3L, Situacao.CONFIRMADA, Gravidade.LEVE),
                naoMedida(14, 3L, Situacao.PENDENTE, null),
                naoMedida(15, 3L, Situacao.DESCARTADA, null));

        Indicadores indicadores = CalculoDosIndicadores.calcular(List.of(medida), sinalizacoes);

        assertThat(indicadores.taxaDeErros()).isEqualTo(new TaxaDeErros(1, 10, 0));
        assertThat(indicadores.fora()).isEqualTo(new ForaDasMetricas(0, 0, 0, 0, 0, 2));
    }

    // ---------------------------------------------------------------------------------------------
    // Recortes
    // ---------------------------------------------------------------------------------------------

    /** Como a que perdeu a sessão, a de sessão ainda não medida só tem grupo no recorte por versão, que ela conhece. */
    @Test
    void sessaoAindaNaoMedidaSoTemGrupoNoRecortePorVersao() {
        var daVersao20 = new SessaoMedida(1, 20, 200, 7, TipoDaSessao.SIMULACAO, 4, DEZ_RESPOSTAS, null, FIM);
        List<SinalizacaoMedida> sinalizacoes =
                List.of(new SinalizacaoMedida(10, 9L, 21, Situacao.CONFIRMADA, Gravidade.GRAVE, true));

        List<IndicadoresDoGrupo> porVersao =
                CalculoDosIndicadores.porRecorte(Recorte.VERSAO, List.of(daVersao20), sinalizacoes);
        assertThat(porVersao).extracting(IndicadoresDoGrupo::id).containsExactly(20L, 21L);
        assertThat(porVersao.get(1).indicadores().fora().confirmadasDeSessoesAindaNaoMedidas()).isEqualTo(1);

        for (Recorte recorte : List.of(Recorte.CENARIO, Recorte.TURMA, Recorte.SESSAO)) {
            List<IndicadoresDoGrupo> grupos = CalculoDosIndicadores.porRecorte(recorte, List.of(daVersao20), sinalizacoes);
            assertThat(grupos).as(recorte.name()).hasSize(1);
            assertThat(grupos.get(0).indicadores().fora().confirmadasDeSessoesAindaNaoMedidas()).as(recorte.name()).isZero();
        }
    }

    @Test
    void recortePorVersaoLevaAsSinalizacoesDeCadaSessaoEAsSemSessaoDaVersao() {
        var daVersao20 = new SessaoMedida(1, 20, 200, 7, TipoDaSessao.SIMULACAO, 4, DEZ_RESPOSTAS, null, FIM);
        var daVersao21 = new SessaoMedida(2, 21, 200, 8, TipoDaSessao.SIMULACAO, 3,
                new ContadoresDaSessao(8, 20, 1200, 0), null, FIM);
        List<SinalizacaoMedida> sinalizacoes = List.of(
                new SinalizacaoMedida(10, 1L, 20, Situacao.CONFIRMADA, Gravidade.GRAVE),
                new SinalizacaoMedida(11, 2L, 21, Situacao.CONFIRMADA, Gravidade.MODERADA),
                new SinalizacaoMedida(12, 2L, 21, Situacao.CONFIRMADA, Gravidade.GRAVE),
                new SinalizacaoMedida(13, null, 22, Situacao.CONFIRMADA, Gravidade.GRAVE));

        List<IndicadoresDoGrupo> grupos =
                CalculoDosIndicadores.porRecorte(Recorte.VERSAO, List.of(daVersao21, daVersao20), sinalizacoes);

        assertThat(grupos).extracting(IndicadoresDoGrupo::id).containsExactly(20L, 21L, 22L);
        assertThat(grupos).allMatch(grupo -> grupo.recorte() == Recorte.VERSAO);
        assertThat(grupos.get(0).indicadores().taxaDeErros()).isEqualTo(new TaxaDeErros(1, 10, 0));
        assertThat(grupos.get(1).indicadores().taxaDeErros()).isEqualTo(new TaxaDeErros(2, 20, 0));
        assertThat(grupos.get(1).indicadores().taxaDeErros().taxa().valor()).contains(new BigDecimal("0.1000"));
        // A versão só com uma sinalização sem sessão: sem respostas, sem taxa, e a sinalização à parte.
        assertThat(grupos.get(2).indicadores().taxaDeErros().taxa().valor()).isEmpty();
        assertThat(grupos.get(2).indicadores().fora().sinalizacoesSemSessao()).isEqualTo(1);
    }

    @Test
    void recortePorCenarioSomaAsVersoes() {
        var daVersao20 = new SessaoMedida(1, 20, 200, 7, TipoDaSessao.SIMULACAO, 4, DEZ_RESPOSTAS, null, FIM);
        var daVersao21 = new SessaoMedida(2, 21, 200, 8, TipoDaSessao.SIMULACAO, 2, DEZ_RESPOSTAS, null, FIM);
        var outroCenario = new SessaoMedida(3, 30, 300, 7, TipoDaSessao.SIMULACAO, 5, DEZ_RESPOSTAS, null, FIM);

        List<IndicadoresDoGrupo> grupos = CalculoDosIndicadores.porRecorte(
                Recorte.CENARIO,
                List.of(daVersao20, daVersao21, outroCenario),
                List.of(new SinalizacaoMedida(10, 2L, 21, Situacao.CONFIRMADA, Gravidade.GRAVE),
                        new SinalizacaoMedida(11, null, 20, Situacao.CONFIRMADA, Gravidade.GRAVE)));

        assertThat(grupos).extracting(IndicadoresDoGrupo::id).containsExactly(200L, 300L);
        assertThat(grupos.get(0).indicadores().simulacao().engajamento().sessoes()).isEqualTo(2);
        assertThat(grupos.get(0).indicadores().taxaDeErros()).isEqualTo(new TaxaDeErros(1, 20, 0));
        // A sinalização sem sessão só tem grupo no recorte por versão.
        assertThat(grupos.get(0).indicadores().fora().sinalizacoesSemSessao()).isZero();
    }

    @Test
    void recortePorTurmaEPorSessao() {
        var turma7 = new SessaoMedida(1, 20, 200, 7, TipoDaSessao.SIMULACAO, 4, DEZ_RESPOSTAS, null, FIM);
        var outraDaTurma7 = new SessaoMedida(2, 21, 200, 7, TipoDaSessao.SIMULACAO, 2, DEZ_RESPOSTAS, null, FIM);
        var turma8 = new SessaoMedida(3, 20, 200, 8, TipoDaSessao.SIMULACAO, null, DEZ_RESPOSTAS, null, FIM);

        List<IndicadoresDoGrupo> porTurma =
                CalculoDosIndicadores.porRecorte(Recorte.TURMA, List.of(turma8, turma7, outraDaTurma7), List.of());
        List<IndicadoresDoGrupo> porSessao =
                CalculoDosIndicadores.porRecorte(Recorte.SESSAO, List.of(turma8, turma7, outraDaTurma7), List.of());

        assertThat(porTurma).extracting(IndicadoresDoGrupo::id).containsExactly(7L, 8L);
        assertThat(porTurma.get(0).indicadores().simulacao().uso().sessoes()).isEqualTo(2);
        // A turma só com sessão sem nota aparece, com a sessão contada à parte (RN-28).
        assertThat(porTurma.get(1).indicadores().simulacao().uso()).isEqualTo(Uso.vazio());
        assertThat(porTurma.get(1).indicadores().fora().sessoesSemNota()).isEqualTo(1);
        assertThat(porSessao).extracting(IndicadoresDoGrupo::id).containsExactly(1L, 2L, 3L);
    }

    /** Todo recorte tem uma chave; nenhum agrupa por professor (RN-31). */
    @ParameterizedTest
    @EnumSource(Recorte.class)
    void todoRecorteAgrupa(Recorte recorte) {
        var sessao = simulacao(1, 4, DEZ_RESPOSTAS, null);

        assertThat(CalculoDosIndicadores.porRecorte(recorte, List.of(sessao), List.of())).hasSize(1);
        assertThat(recorte.name()).doesNotContain("PROFESSOR");
    }

    // ---------------------------------------------------------------------------------------------

    private static SessaoMedida simulacao(long id, Integer engajamento, ContadoresDaSessao contadores, QuizDaSessao quiz) {
        return sessao(id, TipoDaSessao.SIMULACAO, engajamento, contadores, quiz);
    }

    private static SessaoMedida sessao(
            long id, TipoDaSessao tipo, Integer engajamento, ContadoresDaSessao contadores, QuizDaSessao quiz) {
        return new SessaoMedida(id, 20, 200, 7, tipo, engajamento, contadores, quiz, FIM);
    }

    private static SinalizacaoMedida confirmada(long id, Long sessaoId, Gravidade gravidade) {
        return new SinalizacaoMedida(id, sessaoId, 20, Situacao.CONFIRMADA, gravidade);
    }

    private static SinalizacaoMedida descartada(long id, Long sessaoId) {
        return new SinalizacaoMedida(id, sessaoId, 20, Situacao.DESCARTADA, null);
    }

    private static SinalizacaoMedida naoMedida(long id, long sessaoId, Situacao situacao, Gravidade gravidade) {
        return new SinalizacaoMedida(id, sessaoId, 20, situacao, gravidade, true);
    }

    private static SinalizacaoMedida pendente(long id, Long sessaoId) {
        return new SinalizacaoMedida(id, sessaoId, 20, Situacao.PENDENTE, null);
    }
}
