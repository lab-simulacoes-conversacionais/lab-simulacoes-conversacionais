package br.ufg.inf.labsimulacoes.sessoes.aplicacao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import br.ufg.inf.labsimulacoes.sessoes.aplicacao.RetencaoDaSessao.Desfecho;
import br.ufg.inf.labsimulacoes.sessoes.dominio.EstadoDaSessao;
import br.ufg.inf.labsimulacoes.sessoes.dominio.ExclusaoDasConversas;
import br.ufg.inf.labsimulacoes.sessoes.dominio.HistoricoDaSessao;
import br.ufg.inf.labsimulacoes.sessoes.dominio.MensagemExibida;
import br.ufg.inf.labsimulacoes.sessoes.dominio.MensagemExibida.Autoria;
import br.ufg.inf.labsimulacoes.sessoes.dominio.RegistroDoEncerramento;
import br.ufg.inf.labsimulacoes.sessoes.dominio.Sessao;
import br.ufg.inf.labsimulacoes.sessoes.dominio.SessaoNaoEncontrada;
import br.ufg.inf.labsimulacoes.sessoes.dominio.Sessoes;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

/** A retenção das conversas de cada sessão (RN-33), sem banco. No PostgreSQL real, no {@link RetencaoAposOPrazoTest}. */
class RetencaoDaSessaoTest {

    private static final long ID = 7;
    private static final Instant INICIO = Instant.parse("2027-05-10T13:00:00Z");
    /** Vinte minutos de conversa, sem pausa. */
    private static final Instant ENCERRAMENTO = INICIO.plusSeconds(1200);
    private static final Duration SEM_ATIVIDADE = Duration.ofHours(6);
    private static final Instant DEPOIS_DO_PRAZO = Instant.parse("2027-09-29T06:00:00Z");
    private static final RegistroDoEncerramento GRAVADO = new RegistroDoEncerramento(null, 1, 1, 1200, 0);

    private final Sessoes sessoes = mock(Sessoes.class);
    private final ExclusaoDasConversas exclusao = mock(ExclusaoDasConversas.class);
    private final RetencaoDaSessao retencao = new RetencaoDaSessao(sessoes, exclusao, SEM_ATIVIDADE);

    /** A sessão é travada antes de tudo, como na gravação de uma resposta que chega depois do encerramento. */
    @Test
    void apagaAConversaDaEncerradaComContadores() {
        Sessao encerrada = encerrada();
        dadaASessao(encerrada);
        when(sessoes.registroDoEncerramento(ID)).thenReturn(Optional.of(GRAVADO));
        when(exclusao.apagarMensagens(ID)).thenReturn(2);

        assertThat(retencao.conferir(ID, DEPOIS_DO_PRAZO)).isEqualTo(new Desfecho(false, 2));
        InOrder ordem = inOrder(sessoes, exclusao);
        ordem.verify(sessoes).buscarParaAlterar(ID);
        ordem.verify(exclusao).apagarMensagens(ID);
        verify(exclusao, never()).completarContadores(anyLong(), any());
    }

    /** Os contadores vêm das mensagens e dos eventos, então são gravados antes de as mensagens serem apagadas. */
    @Test
    void calculaOsContadoresQueFaltamAntesDeApagar() {
        dadaASessao(encerrada());
        when(sessoes.registroDoEncerramento(ID)).thenReturn(Optional.empty());
        when(sessoes.contarRespostasDaIa(ID)).thenReturn(1);
        when(exclusao.completarContadores(anyLong(), any())).thenReturn(true);
        when(exclusao.apagarMensagens(ID)).thenReturn(2);

        assertThat(retencao.conferir(ID, DEPOIS_DO_PRAZO)).isEqualTo(new Desfecho(true, 2));
        InOrder ordem = inOrder(exclusao);
        ordem.verify(exclusao).completarContadores(ID, new RegistroDoEncerramento(null, 1, 1, 1200, 0));
        ordem.verify(exclusao).apagarMensagens(ID);
    }

    /** Uma resposta ainda pode chegar à sessão encerrada há pouco: a conversa fica até a execução seguinte. */
    @Test
    void encerradaHaPoucoFicaComAConversa() {
        dadaASessao(encerrada());
        when(sessoes.registroDoEncerramento(ID)).thenReturn(Optional.of(GRAVADO));

        assertThat(retencao.conferir(ID, ENCERRAMENTO.plus(Duration.ofHours(1)))).isEqualTo(Desfecho.NADA);
        verify(exclusao, never()).apagarMensagens(anyLong());
    }

    @Test
    void sessaoAbertaFicaComoEsta() {
        dadaASessao(Sessao.iniciar(1, 2, 3, 40, INICIO).comId(ID));

        assertThat(retencao.conferir(ID, DEPOIS_DO_PRAZO)).isEqualTo(Desfecho.NADA);
        verify(exclusao, never()).completarContadores(anyLong(), any());
        verify(exclusao, never()).apagarMensagens(anyLong());
    }

    @Test
    void sessaoQueSumiuFalha() {
        when(sessoes.buscarParaAlterar(ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> retencao.conferir(ID, DEPOIS_DO_PRAZO)).isInstanceOf(SessaoNaoEncontrada.class);
        verify(exclusao, never()).apagarMensagens(anyLong());
    }

    private void dadaASessao(Sessao sessao) {
        List<MensagemExibida> conversa = List.of(
                new MensagemExibida(Autoria.TURMA, "Quando foi o primeiro voo?", INICIO.plusSeconds(60)),
                new MensagemExibida(Autoria.IA, "Em 1906, em Paris.", INICIO.plusSeconds(70)));
        when(sessoes.buscarParaAlterar(ID)).thenReturn(Optional.of(sessao));
        when(sessoes.historico(ID, EstadoDaSessao.MENSAGENS_GUARDADAS))
                .thenReturn(Optional.of(new HistoricoDaSessao(sessao, List.of(), 1, conversa)));
    }

    private static Sessao encerrada() {
        return Sessao.iniciar(1, 2, 3, 40, INICIO).comId(ID).encerrar(ENCERRAMENTO);
    }
}
