package br.ufg.inf.labsimulacoes.sessoes.aplicacao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import br.ufg.inf.labsimulacoes.sessoes.aplicacao.RetencaoDaSessao.Desfecho;
import br.ufg.inf.labsimulacoes.sessoes.dominio.ExclusaoDasConversas;
import br.ufg.inf.labsimulacoes.sessoes.dominio.ExecucaoDaRetencao;
import br.ufg.inf.labsimulacoes.sessoes.dominio.SessaoNaoEncontrada;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

/**
 * Quando a retenção roda e em que ordem (RN-33, RNF-15), sem banco. O que cada sessão tem apagado e mantido fica no
 * {@link RetencaoDaSessaoTest} e no {@link RetencaoAposOPrazoTest}, no PostgreSQL real.
 */
class RetencaoDasConversasTest {

    private static final ZoneId ESCOLA = ZoneId.of("America/Sao_Paulo");
    private static final LocalDate FIM_DA_POC = LocalDate.of(2027, 6, 30);
    /** O último dia guardado é 28/09/2027; o prazo vence à meia-noite da escola. */
    private static final Instant ANTES_DO_PRAZO = Instant.parse("2027-09-29T02:59:59Z");
    private static final Instant DEPOIS_DO_PRAZO = Instant.parse("2027-09-29T06:00:00Z");

    private final ExclusaoDasConversas exclusao = mock(ExclusaoDasConversas.class);
    private final RetencaoDaSessao porSessao = mock(RetencaoDaSessao.class);

    /** O savepoint de cada sessão só roda o trabalho; o que ele desfaz no banco fica no RetencaoAposOPrazoTest. */
    @BeforeEach
    void isolarSoRodaOTrabalho() {
        when(exclusao.isolado(any())).thenAnswer(chamada -> chamada.<Supplier<?>>getArgument(0).get());
    }

    @Test
    void semOFimDaPocNaoFazNada() {
        RetencaoDasConversas retencao = new RetencaoDasConversas(exclusao, porSessao, " ", ESCOLA);

        assertThat(retencao.executar(DEPOIS_DO_PRAZO)).isEmpty();
        verifyNoInteractions(exclusao, porSessao);
    }

    /** Antes do prazo, nem a execução é registrada. */
    @Test
    void antesDoPrazoNaoFazNada() {
        assertThat(retencao().executar(ANTES_DO_PRAZO)).isEmpty();
        verifyNoInteractions(exclusao, porSessao);
    }

    /** Outra instância está com a trava: esta não apaga nem registra nada. */
    @Test
    void outraExecucaoEmCursoNaoRepete() {
        when(exclusao.travarExecucao()).thenReturn(false);

        assertThat(retencao().executar(DEPOIS_DO_PRAZO)).isEmpty();
        verify(exclusao, never()).sessoesAConferir();
        verifyNoInteractions(porSessao);
        verify(exclusao, never()).registrar(any());
    }

    /**
     * Cada sessão é conferida com a trava já tomada, num savepoint só dela, e a execução registra a soma do que foi
     * feito nelas.
     */
    @Test
    void confereCadaSessaoERegistraOTotal() {
        when(exclusao.travarExecucao()).thenReturn(true);
        when(exclusao.sessoesAConferir()).thenReturn(List.of(1L, 2L, 3L));
        when(porSessao.conferir(1, DEPOIS_DO_PRAZO)).thenReturn(new Desfecho(false, true, 3));
        when(porSessao.conferir(2, DEPOIS_DO_PRAZO)).thenReturn(new Desfecho(true, false, 2));
        when(porSessao.conferir(3, DEPOIS_DO_PRAZO)).thenReturn(Desfecho.NADA);

        Optional<ExecucaoDaRetencao> execucao = retencao().executar(DEPOIS_DO_PRAZO);

        ExecucaoDaRetencao esperada = new ExecucaoDaRetencao(DEPOIS_DO_PRAZO, FIM_DA_POC, 1, 1, 5, 0);
        assertThat(execucao).contains(esperada);
        InOrder ordem = inOrder(exclusao, porSessao);
        ordem.verify(exclusao).travarExecucao();
        ordem.verify(exclusao).isolado(any());
        ordem.verify(porSessao).conferir(1, DEPOIS_DO_PRAZO);
        ordem.verify(exclusao).isolado(any());
        ordem.verify(porSessao).conferir(2, DEPOIS_DO_PRAZO);
        ordem.verify(exclusao).isolado(any());
        ordem.verify(porSessao).conferir(3, DEPOIS_DO_PRAZO);
        ordem.verify(exclusao).registrar(esperada);
    }

    /** Depois do prazo, a execução é registrada mesmo sem nada a conferir (RNF-15). */
    @Test
    void semNadaAConferirRegistraAExecucao() {
        when(exclusao.travarExecucao()).thenReturn(true);
        when(exclusao.sessoesAConferir()).thenReturn(List.of());

        assertThat(retencao().executar(DEPOIS_DO_PRAZO))
                .contains(new ExecucaoDaRetencao(DEPOIS_DO_PRAZO, FIM_DA_POC, 0, 0, 0, 0));
        verifyNoInteractions(porSessao);
    }

    /** Uma sessão com problema fica como estava, sem impedir a exclusão das outras; a falha entra no registro. */
    @Test
    void falhaNumaSessaoNaoImpedeAsOutras() {
        when(exclusao.travarExecucao()).thenReturn(true);
        when(exclusao.sessoesAConferir()).thenReturn(List.of(1L, 9L, 2L));
        when(porSessao.conferir(1, DEPOIS_DO_PRAZO)).thenReturn(new Desfecho(true, false, 2));
        when(porSessao.conferir(9, DEPOIS_DO_PRAZO)).thenThrow(new SessaoNaoEncontrada(9));
        when(porSessao.conferir(2, DEPOIS_DO_PRAZO)).thenReturn(new Desfecho(false, true, 4));

        assertThat(retencao().executar(DEPOIS_DO_PRAZO))
                .contains(new ExecucaoDaRetencao(DEPOIS_DO_PRAZO, FIM_DA_POC, 1, 1, 6, 1));
        verify(exclusao).registrar(new ExecucaoDaRetencao(DEPOIS_DO_PRAZO, FIM_DA_POC, 1, 1, 6, 1));
    }

    /** Se o registro falhar, a execução falha inteira, e o que foi feito nas sessões é desfeito com ela. */
    @Test
    void falhaNoRegistroFalhaAExecucao() {
        when(exclusao.travarExecucao()).thenReturn(true);
        when(exclusao.sessoesAConferir()).thenReturn(List.of());
        doThrow(new IllegalStateException("banco fora do ar")).when(exclusao).registrar(any());

        assertThatThrownBy(() -> retencao().executar(DEPOIS_DO_PRAZO))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("banco fora do ar");
        verify(porSessao, never()).conferir(anyLong(), any());
    }

    @Test
    void fimDaPocQueNaoEhDataImpedeASubida() {
        assertThatThrownBy(() -> new RetencaoDasConversas(exclusao, porSessao, "30/06/2027", ESCOLA))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("sessoes.retencao.fim-da-poc precisa ser uma data no formato AAAA-MM-DD, e veio '30/06/2027'");
    }

    private RetencaoDasConversas retencao() {
        return new RetencaoDasConversas(exclusao, porSessao, FIM_DA_POC.toString(), ESCOLA);
    }
}
