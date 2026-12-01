package br.ufg.inf.labsimulacoes.sessoes.aplicacao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import br.ufg.inf.labsimulacoes.sessoes.dominio.ExclusaoDasConversas;
import br.ufg.inf.labsimulacoes.sessoes.dominio.ExecucaoDaRetencao;
import br.ufg.inf.labsimulacoes.sessoes.dominio.HistoricoDaSessao;
import br.ufg.inf.labsimulacoes.sessoes.dominio.RegistroDoEncerramento;
import br.ufg.inf.labsimulacoes.sessoes.dominio.Sessao;
import br.ufg.inf.labsimulacoes.sessoes.dominio.Sessoes;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

/**
 * Quando a retenção roda e em que ordem (RN-33, RNF-15), sem banco. O que cada passo apaga e mantém fica no
 * {@link RetencaoAposOPrazoTest}, no PostgreSQL real.
 */
class RetencaoDasConversasTest {

    private static final ZoneId ESCOLA = ZoneId.of("America/Sao_Paulo");
    private static final LocalDate FIM_DA_POC = LocalDate.of(2027, 6, 30);
    /** O último dia guardado é 28/09/2027; o prazo vence à meia-noite da escola. */
    private static final Instant ANTES_DO_PRAZO = Instant.parse("2027-09-29T02:59:59Z");
    private static final Instant DEPOIS_DO_PRAZO = Instant.parse("2027-09-29T06:00:00Z");

    private final ExclusaoDasConversas exclusao = mock(ExclusaoDasConversas.class);
    private final Sessoes sessoes = mock(Sessoes.class);

    @Test
    void semOFimDaPocNaoFazNada() {
        RetencaoDasConversas retencao = new RetencaoDasConversas(exclusao, sessoes, " ", ESCOLA);

        assertThat(retencao.executar(DEPOIS_DO_PRAZO)).isEmpty();
        verifyNoInteractions(exclusao, sessoes);
    }

    /** Antes do prazo, nem a execução é registrada. */
    @Test
    void antesDoPrazoNaoFazNada() {
        assertThat(retencao().executar(ANTES_DO_PRAZO)).isEmpty();
        verifyNoInteractions(exclusao, sessoes);
    }

    /** Outra instância está com a trava: esta não apaga nem registra nada. */
    @Test
    void outraExecucaoEmCursoNaoRepete() {
        when(exclusao.travarExecucao()).thenReturn(false);

        assertThat(retencao().executar(DEPOIS_DO_PRAZO)).isEmpty();
        verify(exclusao, never()).encerradasSemContadores();
        verify(exclusao, never()).apagarMensagensDasEncerradas();
        verify(exclusao, never()).registrar(any());
    }

    /** Os contadores são calculados antes de as mensagens, de onde eles vêm, serem apagadas. */
    @Test
    void calculaOsContadoresQueFaltamAntesDeApagarERegistra() {
        Sessao primeira = encerrada(1);
        Sessao segunda = encerrada(2);
        when(exclusao.travarExecucao()).thenReturn(true);
        when(exclusao.encerradasSemContadores()).thenReturn(List.of(1L, 2L));
        when(sessoes.historico(1, 0)).thenReturn(Optional.of(new HistoricoDaSessao(primeira, List.of(), 3, List.of())));
        when(sessoes.historico(2, 0)).thenReturn(Optional.of(new HistoricoDaSessao(segunda, List.of(), 1, List.of())));
        when(sessoes.contarRespostasDaIa(1)).thenReturn(3);
        when(sessoes.contarRespostasDaIa(2)).thenReturn(0);
        when(exclusao.completarContadores(anyLong(), any())).thenReturn(true);
        when(exclusao.apagarMensagensDasEncerradas()).thenReturn(42);

        Optional<ExecucaoDaRetencao> execucao = retencao().executar(DEPOIS_DO_PRAZO);

        ExecucaoDaRetencao esperada = new ExecucaoDaRetencao(DEPOIS_DO_PRAZO, FIM_DA_POC, 2, 42);
        assertThat(execucao).contains(esperada);
        InOrder ordem = inOrder(exclusao);
        ordem.verify(exclusao).travarExecucao();
        ordem.verify(exclusao).completarContadores(1, new RegistroDoEncerramento(null, 3, 3, 1200, 0));
        ordem.verify(exclusao).completarContadores(2, new RegistroDoEncerramento(null, 1, 0, 1200, 0));
        ordem.verify(exclusao).apagarMensagensDasEncerradas();
        ordem.verify(exclusao).registrar(esperada);
    }

    /** Uma sessão que outra transação completou no meio não conta como calculada aqui. */
    @Test
    void contaSoOsContadoresQueGravou() {
        when(exclusao.travarExecucao()).thenReturn(true);
        when(exclusao.encerradasSemContadores()).thenReturn(List.of(1L));
        when(sessoes.historico(1, 0)).thenReturn(Optional.of(new HistoricoDaSessao(encerrada(1), List.of(), 0, List.of())));
        when(exclusao.completarContadores(anyLong(), any())).thenReturn(false);

        assertThat(retencao().executar(DEPOIS_DO_PRAZO))
                .contains(new ExecucaoDaRetencao(DEPOIS_DO_PRAZO, FIM_DA_POC, 0, 0));
    }

    /** Sem a sessão, a execução falha inteira, e nada é apagado nem registrado. */
    @Test
    void sessaoQueSumiuFalhaAExecucao() {
        when(exclusao.travarExecucao()).thenReturn(true);
        when(exclusao.encerradasSemContadores()).thenReturn(List.of(9L));
        when(sessoes.historico(9, 0)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> retencao().executar(DEPOIS_DO_PRAZO))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("A sessão 9 sumiu durante a retenção");
        verify(exclusao, never()).apagarMensagensDasEncerradas();
        verify(exclusao, never()).registrar(any());
    }

    @Test
    void fimDaPocQueNaoEhDataImpedeASubida() {
        assertThatThrownBy(() -> new RetencaoDasConversas(exclusao, sessoes, "30/06/2027", ESCOLA))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("sessoes.retencao.fim-da-poc precisa ser uma data no formato AAAA-MM-DD, e veio '30/06/2027'");
    }

    private RetencaoDasConversas retencao() {
        return new RetencaoDasConversas(exclusao, sessoes, FIM_DA_POC.toString(), ESCOLA);
    }

    /** Vinte minutos de conversa, sem pausa. */
    private static Sessao encerrada(long id) {
        Instant inicio = Instant.parse("2027-05-10T13:00:00Z");
        return Sessao.iniciar(1, 2, 3, 40, inicio).comId(id).encerrar(inicio.plusSeconds(1200));
    }
}
