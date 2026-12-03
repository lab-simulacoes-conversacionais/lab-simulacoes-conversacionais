package br.ufg.inf.labsimulacoes.metricas.dominio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * RF-31, decisão provisória: a visão restrita só mostra os números de um conjunto com o mínimo de sessões nas métricas,
 * e de cada lado da comparação; a completa mostra todos. Sem banco nem Spring.
 */
class VisaoDasMetricasTest {

    private static final Instant FIM = Instant.parse("2026-11-30T15:00:00Z");
    private static final ContadoresDaSessao CONTADORES = new ContadoresDaSessao(4, 4, 600, 0);
    private static final QuizDaSessao QUIZ = new QuizDaSessao(20, 2, 40, 30);
    private static final VisaoDasMetricas RESTRITA = VisaoDasMetricas.restrita(3);

    @Test
    void restritaAbaixoDoMinimoNaoTrazNenhumNumero() {
        Indicadores duas = indicadores(sessoes(TipoDaSessao.SIMULACAO, 2));

        assertThat(RESTRITA.doConjunto(duas)).isEqualTo(new Medicao.Insuficiente<>(3));
    }

    @Test
    void restritaNoMinimoTrazOsNumeros() {
        Indicadores tres = indicadores(sessoes(TipoDaSessao.SIMULACAO, 3));

        assertThat(RESTRITA.doConjunto(tres)).isEqualTo(new Medicao.Disponivel<>(tres));
    }

    /**
     * O caso da revisão: duas aulas expositivas e uma simulação somam 3, mas a simulação mostraria os números de uma
     * aula só. O mínimo vale para cada tipo, e não para a soma.
     */
    @Test
    void duasDeControleEUmaSimulacaoSaoInsuficientes() {
        List<SessaoMedida> sessoes = new ArrayList<>(sessoes(TipoDaSessao.CONTROLE, 2));
        sessoes.add(sessao(9, TipoDaSessao.SIMULACAO, 4, QUIZ));

        assertThat(RESTRITA.doConjunto(indicadores(sessoes))).isEqualTo(new Medicao.Insuficiente<>(3));
    }

    /** Uma parte entre 1 e o mínimo deixa o conjunto insuficiente, mesmo com o outro tipo no mínimo. */
    @Test
    void tresSimulacoesEUmaDeControleSaoInsuficientes() {
        List<SessaoMedida> sessoes = new ArrayList<>(sessoes(TipoDaSessao.SIMULACAO, 3));
        sessoes.add(sessao(9, TipoDaSessao.CONTROLE, 3, QUIZ));

        assertThat(RESTRITA.doConjunto(indicadores(sessoes))).isEqualTo(new Medicao.Insuficiente<>(3));
    }

    @Test
    void cadaTipoComOMinimoEDisponivel() {
        List<SessaoMedida> sessoes = new ArrayList<>(sessoes(TipoDaSessao.SIMULACAO, 3));
        for (int id = 11; id <= 13; id++) {
            sessoes.add(sessao(id, TipoDaSessao.CONTROLE, 3, QUIZ));
        }

        assertThat(RESTRITA.doConjunto(indicadores(sessoes))).isInstanceOf(Medicao.Disponivel.class);
    }

    /** O quiz só soma as sessões que o registraram: três simulações com um quiz só mostrariam o quiz de uma aula. */
    @Test
    void quizDeMenosDeixaOConjuntoInsuficiente() {
        List<SessaoMedida> umQuiz = List.of(
                sessao(1, TipoDaSessao.SIMULACAO, 4, QUIZ),
                sessao(2, TipoDaSessao.SIMULACAO, 4, null),
                sessao(3, TipoDaSessao.SIMULACAO, 4, null));
        List<SessaoMedida> nenhumQuiz = List.of(
                sessao(1, TipoDaSessao.SIMULACAO, 4, null),
                sessao(2, TipoDaSessao.SIMULACAO, 4, null),
                sessao(3, TipoDaSessao.SIMULACAO, 4, null));

        assertThat(RESTRITA.doConjunto(indicadores(umQuiz))).isEqualTo(new Medicao.Insuficiente<>(3));
        assertThat(RESTRITA.doConjunto(indicadores(nenhumQuiz))).isInstanceOf(Medicao.Disponivel.class);
    }

    /** O uso conta as sessões com contadores: com nota e sem contadores, a parte do uso fica abaixo do mínimo. */
    @Test
    void usoDeMenosDeixaOConjuntoInsuficiente() {
        List<SessaoMedida> sessoes = List.of(
                sessao(1, TipoDaSessao.SIMULACAO, 4, null),
                new SessaoMedida(2, 20, 200, 7, TipoDaSessao.SIMULACAO, 4, null, null, FIM),
                new SessaoMedida(3, 20, 200, 7, TipoDaSessao.SIMULACAO, 4, null, null, FIM));

        assertThat(RESTRITA.doConjunto(indicadores(sessoes))).isEqualTo(new Medicao.Insuficiente<>(3));
    }

    /** A sessão sem nota não conta (RN-28). */
    @Test
    void sessaoSemNotaNaoConta() {
        List<SessaoMedida> duasEUmaSemNota = new ArrayList<>(sessoes(TipoDaSessao.SIMULACAO, 2));
        duasEUmaSemNota.add(sessao(9, TipoDaSessao.SIMULACAO, null, null));

        assertThat(RESTRITA.doConjunto(indicadores(duasEUmaSemNota))).isEqualTo(new Medicao.Insuficiente<>(3));
    }

    /** A completa mostra até o conjunto vazio. */
    @Test
    void completaTrazOsNumerosDeTodoConjunto() {
        Indicadores vazio = indicadores(List.of());
        Indicadores uma = indicadores(sessoes(TipoDaSessao.SIMULACAO, 1));

        assertThat(VisaoDasMetricas.completa().doConjunto(vazio)).isEqualTo(new Medicao.Disponivel<>(vazio));
        assertThat(VisaoDasMetricas.completa().doConjunto(uma)).isEqualTo(new Medicao.Disponivel<>(uma));
    }

    /** RN-30: a comparação existe com uma sessão de cada lado; a visão restrita pede o mínimo em cada um. */
    @Test
    void comparacaoRestritaPedeOMinimoEmCadaLado() {
        ComparacaoComAulaExpositiva tresEDuas = comparacao(3, 2);
        ComparacaoComAulaExpositiva tresETres = comparacao(3, 3);

        assertThat(RESTRITA.daComparacao(tresEDuas)).isEqualTo(new Medicao.Insuficiente<>(3));
        assertThat(RESTRITA.daComparacao(comparacao(2, 3))).isEqualTo(new Medicao.Insuficiente<>(3));
        assertThat(RESTRITA.daComparacao(tresETres)).isEqualTo(new Medicao.Disponivel<>(tresETres));
        assertThat(VisaoDasMetricas.completa().daComparacao(comparacao(1, 1))).isInstanceOf(Medicao.Disponivel.class);
    }

    @ParameterizedTest
    @ValueSource(ints = {0, -1})
    void minimoMenorQueUmERecusado(int minimo) {
        assertThatThrownBy(() -> VisaoDasMetricas.restrita(minimo))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("O mínimo de sessões é de 1 em diante, e veio " + minimo);
    }

    private static Indicadores indicadores(List<SessaoMedida> sessoes) {
        return CalculoDosIndicadores.calcular(sessoes, List.of());
    }

    private static List<SessaoMedida> sessoes(TipoDaSessao tipo, int quantas) {
        List<SessaoMedida> sessoes = new ArrayList<>();
        for (int id = 1; id <= quantas; id++) {
            sessoes.add(sessao(id, tipo, 4, QUIZ));
        }
        return sessoes;
    }

    /** Uma comparação da mesma versão e série, com este número de sessões de cada lado, todas com nota e quiz. */
    private static ComparacaoComAulaExpositiva comparacao(int simulacoes, int controles) {
        List<SessaoMedida> sessoes = new ArrayList<>();
        for (int id = 1; id <= simulacoes; id++) {
            sessoes.add(sessao(id, TipoDaSessao.SIMULACAO, 4, QUIZ));
        }
        for (int id = 1; id <= controles; id++) {
            sessoes.add(sessao(100 + id, TipoDaSessao.CONTROLE, 3, QUIZ));
        }
        return ComparacaoComAulaExpositiva.disponiveis(sessoes, Map.of(7L, "8º ano")).getFirst();
    }

    private static SessaoMedida sessao(long id, TipoDaSessao tipo, Integer nota, QuizDaSessao quiz) {
        return new SessaoMedida(id, 20, 200, 7, tipo, nota, CONTADORES, quiz, FIM);
    }
}
