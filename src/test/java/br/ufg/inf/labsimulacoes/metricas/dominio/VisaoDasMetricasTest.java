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

    /** Contam as sessões dos dois tipos que entram nas métricas; a sem nota, não (RN-28). */
    @Test
    void contamAsSessoesComNotaDosDoisTipos() {
        List<SessaoMedida> duasEUmaDeControle = new ArrayList<>(sessoes(TipoDaSessao.SIMULACAO, 2));
        duasEUmaDeControle.add(sessao(9, TipoDaSessao.CONTROLE, 3, null));
        assertThat(RESTRITA.doConjunto(indicadores(duasEUmaDeControle))).isInstanceOf(Medicao.Disponivel.class);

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
