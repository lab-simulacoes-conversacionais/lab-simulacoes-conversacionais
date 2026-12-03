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

import br.ufg.inf.labsimulacoes.eventos.RegistroDaSessaoAtualizado;
import br.ufg.inf.labsimulacoes.eventos.SessaoEncerrada;
import br.ufg.inf.labsimulacoes.sessoes.aplicacao.RetencaoDaSessao.Desfecho;
import br.ufg.inf.labsimulacoes.sessoes.dominio.EstadoDaSessao;
import br.ufg.inf.labsimulacoes.sessoes.dominio.EstadosDasSessoes;
import br.ufg.inf.labsimulacoes.sessoes.dominio.EventoDaSessao;
import br.ufg.inf.labsimulacoes.sessoes.dominio.ExclusaoDasConversas;
import br.ufg.inf.labsimulacoes.sessoes.dominio.HistoricoDaSessao;
import br.ufg.inf.labsimulacoes.sessoes.dominio.MensagemExibida;
import br.ufg.inf.labsimulacoes.sessoes.dominio.MensagemExibida.Autoria;
import br.ufg.inf.labsimulacoes.sessoes.dominio.MotivoDaPausa;
import br.ufg.inf.labsimulacoes.sessoes.dominio.RegistroDoEncerramento;
import br.ufg.inf.labsimulacoes.sessoes.dominio.Sessao;
import br.ufg.inf.labsimulacoes.sessoes.dominio.SessaoNaoEncontrada;
import br.ufg.inf.labsimulacoes.sessoes.dominio.Sessoes;
import br.ufg.inf.labsimulacoes.sessoes.dominio.StatusDaSessao;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.context.ApplicationEventPublisher;

/** A retenção das conversas de cada sessão (RN-33), sem banco. No PostgreSQL real, no {@link RetencaoAposOPrazoTest}. */
class RetencaoDaSessaoTest {

    private static final long ID = 7;
    private static final Instant INICIO = Instant.parse("2027-05-10T13:00:00Z");
    private static final Instant PERGUNTA = INICIO.plusSeconds(60);
    private static final Instant RESPOSTA = INICIO.plusSeconds(70);
    /** Vinte minutos de conversa, sem pausa. */
    private static final Instant ENCERRAMENTO = INICIO.plusSeconds(1200);
    private static final Duration SEM_ATIVIDADE = Duration.ofHours(6);
    private static final Instant DEPOIS_DO_PRAZO = Instant.parse("2027-09-29T06:00:00Z");
    private static final RegistroDoEncerramento GRAVADO = new RegistroDoEncerramento(null, 1, 1, 1200, 0);

    private final Sessoes sessoes = mock(Sessoes.class);
    private final ExclusaoDasConversas exclusao = mock(ExclusaoDasConversas.class);
    private final EstadosDasSessoes estados = mock(EstadosDasSessoes.class);
    private final ApplicationEventPublisher eventos = mock(ApplicationEventPublisher.class);
    /** A pausa dos 50 minutos de verdade, conferida no momento que a retenção passa, sem o relógio. */
    private final LimiteDeTempo limiteDeTempo =
            new LimiteDeTempo(sessoes, estados, mock(LeituraDaSessao.class), mock(Relogio.class));
    private final RetencaoDaSessao retencao =
            new RetencaoDaSessao(sessoes, exclusao, estados, limiteDeTempo, eventos, SEM_ATIVIDADE);

    /** A sessão é travada antes de tudo, como na gravação de uma resposta que chega depois do encerramento. */
    @Test
    void apagaAConversaDaEncerradaComContadores() {
        dadaASessao(encerrada(), conversa(RESPOSTA));
        when(sessoes.registroDoEncerramento(ID)).thenReturn(Optional.of(GRAVADO));
        when(exclusao.apagarMensagens(ID)).thenReturn(2);

        assertThat(retencao.conferir(ID, DEPOIS_DO_PRAZO)).isEqualTo(new Desfecho(false, false, 2));
        InOrder ordem = inOrder(sessoes, exclusao);
        ordem.verify(sessoes).buscarParaAlterar(ID);
        ordem.verify(exclusao).apagarMensagens(ID);
        verify(exclusao, never()).completarContadores(anyLong(), any());
        verifyNoInteractions(estados, eventos);
    }

    /**
     * Os contadores vêm das mensagens e dos eventos, então são gravados antes de as mensagens serem apagadas. RF-31:
     * por último, o retrato vai às métricas, com os valores lidos da linha que acabou de ganhar os contadores.
     */
    @Test
    void calculaOsContadoresQueFaltamAntesDeApagar() {
        Sessao encerrada = encerrada();
        dadaASessao(encerrada, conversa(RESPOSTA));
        when(sessoes.buscar(ID)).thenReturn(Optional.of(encerrada));
        when(sessoes.registroDoEncerramento(ID)).thenReturn(Optional.empty()).thenReturn(Optional.of(GRAVADO));
        when(sessoes.contarRespostasDaIa(ID)).thenReturn(1);
        when(exclusao.completarContadores(anyLong(), any())).thenReturn(true);
        when(exclusao.apagarMensagens(ID)).thenReturn(2);

        assertThat(retencao.conferir(ID, DEPOIS_DO_PRAZO)).isEqualTo(new Desfecho(false, true, 2));
        InOrder ordem = inOrder(exclusao, eventos);
        ordem.verify(exclusao).completarContadores(ID, new RegistroDoEncerramento(null, 1, 1, 1200, 0));
        ordem.verify(exclusao).apagarMensagens(ID);
        ArgumentCaptor<RegistroDaSessaoAtualizado> publicado = ArgumentCaptor.forClass(RegistroDaSessaoAtualizado.class);
        ordem.verify(eventos).publishEvent(publicado.capture());
        assertThat(publicado.getValue()).isEqualTo(new RegistroDaSessaoAtualizado(
                ID, encerrada.versaoId(), encerrada.turmaId(), SessaoEncerrada.Tipo.SIMULACAO, null, 1, 1, 1200, 0,
                INICIO, ENCERRAMENTO, DEPOIS_DO_PRAZO));
    }

    /** A sessão que já tinha os contadores não muda, e nada vai às métricas. */
    @Test
    void sessaoComContadoresNaoPublicaAtualizacao() {
        dadaASessao(encerrada(), conversa(RESPOSTA));
        when(sessoes.registroDoEncerramento(ID)).thenReturn(Optional.of(GRAVADO));

        retencao.conferir(ID, DEPOIS_DO_PRAZO);

        verify(eventos, never()).publishEvent(any(Object.class));
    }

    /** Uma resposta ainda pode chegar à sessão encerrada há pouco: a conversa fica até a execução seguinte. */
    @Test
    void encerradaHaPoucoFicaComAConversa() {
        dadaASessao(encerrada(), conversa(RESPOSTA));
        when(sessoes.registroDoEncerramento(ID)).thenReturn(Optional.of(GRAVADO));

        assertThat(retencao.conferir(ID, ENCERRAMENTO.plus(Duration.ofHours(1)))).isEqualTo(Desfecho.NADA);
        verify(exclusao, never()).apagarMensagens(anyLong());
    }

    /** A sessão usada há pouco pode estar numa aula: fica aberta, com a conversa. */
    @Test
    void abertaUsadaHaPoucoFicaComoEsta() {
        dadaASessao(aberta(), conversa(RESPOSTA));

        assertThat(retencao.conferir(ID, RESPOSTA.plus(Duration.ofHours(1)))).isEqualTo(Desfecho.NADA);
        verify(sessoes, never()).registrarEncerramento(any(), any());
        verify(exclusao, never()).apagarMensagens(anyLong());
        verifyNoInteractions(estados, eventos);
    }

    /**
     * A esquecida é encerrada no último registro, sem a nota, e então tem a conversa apagada; o Redis e o evento, com
     * os valores gravados, saem depois de tudo o que pode falhar.
     */
    @Test
    void abertaEsquecidaEhEncerradaSemNotaEApagada() {
        dadaASessao(aberta(), conversa(RESPOSTA));
        when(sessoes.contarRespostasDaIa(ID)).thenReturn(1);
        when(exclusao.apagarMensagens(ID)).thenReturn(2);

        assertThat(retencao.conferir(ID, DEPOIS_DO_PRAZO)).isEqualTo(new Desfecho(true, false, 2));

        Sessao encerrada = aberta().encerrar(RESPOSTA);
        RegistroDoEncerramento registro = new RegistroDoEncerramento(null, 1, 1, 70, 0);
        InOrder ordem = inOrder(sessoes, exclusao, estados, eventos);
        ordem.verify(sessoes).registrarEncerramento(encerrada, registro);
        ordem.verify(exclusao).apagarMensagens(ID);
        ordem.verify(estados).gravar(any());
        ordem.verify(eventos).publishEvent(new SessaoEncerrada(ID, 3, 2, 1, SessaoEncerrada.Tipo.SIMULACAO, null, 1, 1, 70, 0, INICIO, RESPOSTA));
        verify(sessoes, never()).registrar(anyLong(), any());
    }

    /** Como no encerramento do professor, a pausa dos 50 minutos entra antes, se chegou (RN-17). */
    @Test
    void esquecidaQuePassouDos50MinutosPausaAntesDeEncerrar() {
        Instant aosSetentaMinutos = INICIO.plus(Duration.ofMinutes(70));
        dadaASessao(aberta(), conversa(aosSetentaMinutos));
        when(sessoes.contarRespostasDaIa(ID)).thenReturn(1);

        assertThat(retencao.conferir(ID, DEPOIS_DO_PRAZO).encerrada()).isTrue();

        // A pausa nunca fica antes do último registro, para o histórico não sair fora de ordem.
        verify(sessoes).registrar(ID, EventoDaSessao.pausa(MotivoDaPausa.LIMITE_50_MINUTOS, aosSetentaMinutos));
        ArgumentCaptor<Sessao> encerrada = ArgumentCaptor.forClass(Sessao.class);
        verify(sessoes).registrarEncerramento(encerrada.capture(), any());
        assertThat(encerrada.getValue().status()).isEqualTo(StatusDaSessao.ENCERRADA);
        assertThat(encerrada.getValue().encerradaEm()).isEqualTo(aosSetentaMinutos);
    }

    @Test
    void sessaoQueSumiuFalha() {
        when(sessoes.buscarParaAlterar(ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> retencao.conferir(ID, DEPOIS_DO_PRAZO)).isInstanceOf(SessaoNaoEncontrada.class);
        verify(exclusao, never()).apagarMensagens(anyLong());
    }

    private void dadaASessao(Sessao sessao, List<MensagemExibida> conversa) {
        when(sessoes.buscarParaAlterar(ID)).thenReturn(Optional.of(sessao));
        when(sessoes.historico(ID, EstadoDaSessao.MENSAGENS_GUARDADAS))
                .thenReturn(Optional.of(new HistoricoDaSessao(sessao, List.of(), 1, conversa)));
    }

    /** Uma pergunta da turma e a resposta do personagem, que chegou no momento dado. */
    private static List<MensagemExibida> conversa(Instant resposta) {
        return List.of(
                new MensagemExibida(Autoria.TURMA, "Quando foi o primeiro voo?", PERGUNTA),
                new MensagemExibida(Autoria.IA, "Em 1906, em Paris.", resposta));
    }

    private static Sessao aberta() {
        return Sessao.iniciar(1, 2, 3, 40, INICIO).comId(ID);
    }

    private static Sessao encerrada() {
        return aberta().encerrar(ENCERRAMENTO);
    }
}
