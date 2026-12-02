package br.ufg.inf.labsimulacoes.sessoes.dominio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;

/** Sessão de controle, a aula expositiva sem simulação (RF-30), sem banco nem tela. */
class SessaoDeControleTest {

    private static final Instant INICIO = Instant.parse("2026-12-01T13:00:00Z");

    @Test
    void sessaoDeControleComecaEmAndamentoLigadaAProfessorTurmaEVersao() {
        Sessao sessao = Sessao.iniciarControle(1, 2, 3, 5, 40, INICIO);

        assertThat(sessao.id()).isNull();
        assertThat(sessao.professorId()).isEqualTo(1);
        assertThat(sessao.turmaId()).isEqualTo(2);
        assertThat(sessao.versaoId()).isEqualTo(3);
        assertThat(sessao.tipo()).isEqualTo(TipoDaSessao.CONTROLE);
        assertThat(sessao.controle()).isTrue();
        assertThat(sessao.status()).isEqualTo(StatusDaSessao.EM_ANDAMENTO);
        assertThat(sessao.iniciadaEm()).isEqualTo(INICIO);
        assertThat(sessao.comId(10).tipo()).isEqualTo(TipoDaSessao.CONTROLE);
    }

    @Test
    void sessaoDeSimulacaoNaoEDeControle() {
        assertThat(Sessao.iniciar(1, 2, 3, 40, INICIO).controle()).isFalse();
    }

    /** RN-30: sem quiz, a sessão de controle não teria o que comparar com a simulação. */
    @Test
    void sessaoDeControleSoComecaComQuiz() {
        assertThatThrownBy(() -> Sessao.iniciarControle(1, 2, 3, 0, 40, INICIO))
                .isInstanceOf(VersaoSemQuiz.class)
                .hasMessageContaining("versão 3");
        assertThat(Sessao.iniciarControle(1, 2, 3, 1, 40, INICIO).controle()).isTrue();
    }

    @Test
    void sessaoDeControleNaoRecebePerguntaNemResponde() {
        Sessao sessao = emAndamento();

        assertThatThrownBy(() -> sessao.aceitarPergunta(EstadoDaSessao.inicial(sessao)))
                .isInstanceOf(SessaoSemConversa.class);
        assertThatThrownBy(sessao::aceitarResposta).isInstanceOf(SessaoSemConversa.class);
    }

    /** A recusa é pelo tipo, que não muda: vale também depois de pausada ou encerrada. */
    @Test
    void sessaoDeControlePausadaOuEncerradaTambemRecusaPorNaoTerConversa() {
        Sessao pausada = emAndamento().pausar(MotivoDaPausa.MANUAL, INICIO).sessao();
        Sessao encerrada = emAndamento().encerrar(INICIO);

        assertThatThrownBy(() -> pausada.aceitarPergunta(EstadoDaSessao.inicial(emAndamento())))
                .isInstanceOf(SessaoSemConversa.class);
        assertThatThrownBy(encerrada::aceitarResposta).isInstanceOf(SessaoSemConversa.class);
    }

    /** RN-17: o limite dos 50 minutos interrompe a conversa, que a sessão de controle não tem. */
    @Test
    void sessaoDeControleNaoPausaPeloTempo() {
        Sessao sessao = emAndamento();

        assertThat(sessao.pausarNoLimiteDeTempo(EstadoDaSessao.inicial(sessao), INICIO.plus(Duration.ofMinutes(90))))
                .isEmpty();
    }

    /** RN-25: a sessão de controle não mostra nada gerado pela IA, então não há erro a corrigir com a turma. */
    @Test
    void suspensaoDoCenarioNaoPausaASessaoDeControle() {
        assertThat(emAndamento().suspenderCenario(INICIO.plusSeconds(60))).isEmpty();
    }

    /** Os controles do professor e o encerramento são os mesmos da simulação (RF-17, RF-29). */
    @Test
    void sessaoDeControlePausaRetomaEEncerraComoASimulacao() {
        Sessao pausada = emAndamento().pausar(MotivoDaPausa.MANUAL, INICIO.plusSeconds(60)).sessao();
        Sessao retomada = pausada.retomar(INICIO.plusSeconds(120)).sessao();
        Sessao encerrada = retomada.encerrar(INICIO.plusSeconds(180));

        assertThat(pausada.status()).isEqualTo(StatusDaSessao.PAUSADA);
        assertThat(retomada.status()).isEqualTo(StatusDaSessao.EM_ANDAMENTO);
        assertThat(encerrada.status()).isEqualTo(StatusDaSessao.ENCERRADA);
        assertThat(encerrada.tipo()).isEqualTo(TipoDaSessao.CONTROLE);
    }

    private static Sessao emAndamento() {
        return Sessao.iniciarControle(1, 2, 3, 5, 40, INICIO).comId(10);
    }
}
