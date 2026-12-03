package br.ufg.inf.labsimulacoes.sessoes.aplicacao;

import br.ufg.inf.labsimulacoes.eventos.SessaoEncerrada;
import br.ufg.inf.labsimulacoes.sessoes.dominio.EstadoDaSessao;
import br.ufg.inf.labsimulacoes.sessoes.dominio.EstadosDasSessoes;
import br.ufg.inf.labsimulacoes.sessoes.dominio.ExclusaoDasConversas;
import br.ufg.inf.labsimulacoes.sessoes.dominio.HistoricoDaSessao;
import br.ufg.inf.labsimulacoes.sessoes.dominio.MudancaNaSessao;
import br.ufg.inf.labsimulacoes.sessoes.dominio.RegistroDoEncerramento;
import br.ufg.inf.labsimulacoes.sessoes.dominio.Sessao;
import br.ufg.inf.labsimulacoes.sessoes.dominio.SessaoNaoEncontrada;
import br.ufg.inf.labsimulacoes.sessoes.dominio.Sessoes;
import br.ufg.inf.labsimulacoes.sessoes.dominio.StatusDaSessao;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

/**
 * A retenção das conversas de uma sessão (RN-33), chamada pela {@link RetencaoDasConversas} para cada sessão a
 * conferir depois do prazo.
 *
 * <p>Roda na transação da execução, num savepoint só da sessão ({@link ExclusaoDasConversas#isolado}): se algo
 * falhar nela, só o que foi feito nela é desfeito, e a execução segue com as outras. A sessão é travada como na
 * gravação da resposta da IA que chega depois do encerramento ({@link ConversaDaSessao}), para as duas não se
 * cruzarem.
 */
@Component
class RetencaoDaSessao {

    /**
     * O que a retenção fez numa sessão.
     *
     * @param encerrada se a sessão aberta tinha ficado esquecida e foi encerrada
     * @param contadoresCalculados se a sessão encerrada estava sem os contadores e os recebeu
     * @param mensagensApagadas quantas mensagens da sessão foram apagadas
     */
    record Desfecho(boolean encerrada, boolean contadoresCalculados, int mensagensApagadas) {

        static final Desfecho NADA = new Desfecho(false, false, 0);
    }

    private final Sessoes sessoes;
    private final ExclusaoDasConversas exclusao;
    private final EstadosDasSessoes estados;
    private final LimiteDeTempo limiteDeTempo;
    private final ApplicationEventPublisher eventos;
    private final Duration semAtividade;

    /**
     * @param semAtividade por quanto tempo, no mínimo, a sessão precisa estar sem nenhum registro para ficar
     *     esquecida e para a conversa dela ser apagada; bem mais que o tempo de uma resposta da IA
     */
    RetencaoDaSessao(
            Sessoes sessoes,
            ExclusaoDasConversas exclusao,
            EstadosDasSessoes estados,
            LimiteDeTempo limiteDeTempo,
            ApplicationEventPublisher eventos,
            @Value("${sessoes.retencao.sem-atividade}") Duration semAtividade) {
        this.sessoes = sessoes;
        this.exclusao = exclusao;
        this.estados = estados;
        this.limiteDeTempo = limiteDeTempo;
        this.eventos = eventos;
        this.semAtividade = Objects.requireNonNull(semAtividade, "semAtividade");
    }

    /**
     * Encerra a sessão aberta que ficou esquecida ({@link Sessao#esquecida}) e calcula os contadores da encerrada que
     * está sem eles, a partir das mensagens e dos eventos. Então apaga as mensagens, se o domínio liberar
     * ({@link Sessao#conversaPodeSerApagada}). A sessão aberta usada há pouco fica como está. Os contadores
     * calculados vão às métricas pelo {@link br.ufg.inf.labsimulacoes.eventos.RegistroDaSessaoAtualizado}.
     *
     * @throws SessaoNaoEncontrada se a sessão não existir mais
     */
    Desfecho conferir(long sessaoId, Instant agora) {
        Sessao sessao = sessoes.buscarParaAlterar(sessaoId).orElseThrow(() -> new SessaoNaoEncontrada(sessaoId));
        HistoricoDaSessao historico = sessoes.historico(sessaoId, EstadoDaSessao.MENSAGENS_GUARDADAS)
                .orElseThrow(() -> new SessaoNaoEncontrada(sessaoId));
        EstadoDaSessao estado = EstadoDaSessao.reconstruir(historico);
        if (sessao.status() != StatusDaSessao.ENCERRADA) {
            return sessao.esquecida(estado, agora, semAtividade)
                    ? encerrarEsquecida(sessao, estado, agora)
                    : Desfecho.NADA;
        }
        RegistroDoEncerramento registro = sessoes.registroDoEncerramento(sessaoId).orElse(null);
        boolean calculados = false;
        if (registro == null) {
            registro = RegistroDoEncerramento.refazer(historico, sessoes.contarRespostasDaIa(sessaoId));
            calculados = exclusao.completarContadores(sessaoId, registro);
        }
        int apagadas = apagarSePuder(sessao, registro, estado, agora);
        if (calculados) {
            // RF-31: por último, como no encerramento da esquecida. A sessão antiga nunca publicou o SessaoEncerrada,
            // e as métricas a recebem por este retrato, lido da linha que acabou de ganhar os contadores.
            eventos.publishEvent(EventosDaSessao.atualizacao(sessoes, sessaoId, agora));
        }
        return new Desfecho(false, calculados, apagadas);
    }

    /**
     * Encerra como o professor encerraria, com a pausa dos 50 minutos antes, se ela chegou (RN-17), mas no último
     * registro da sessão e sem a nota, que só o professor dá: a sessão fica fora das métricas (RN-28). Publica
     * {@link SessaoEncerrada} com os valores gravados, como o encerramento comum.
     */
    private Desfecho encerrarEsquecida(Sessao aberta, EstadoDaSessao antes, Instant agora) {
        Sessao sessao = aberta;
        EstadoDaSessao estado = antes;
        Optional<MudancaNaSessao> peloTempo =
                limiteDeTempo.pausarSeChegou(sessao, estado, sessao.ultimoRegistro(estado));
        if (peloTempo.isPresent()) {
            sessao = peloTempo.get().sessao();
            estado = estado.aplicar(peloTempo.get().evento());
        }
        Sessao encerrada = sessao.encerrarEsquecida(estado);
        EstadoDaSessao depois = estado.encerrar(encerrada.encerradaEm());
        RegistroDoEncerramento registro = RegistroDoEncerramento.calcular(
                encerrada, depois, null, sessoes.contarRespostasDaIa(encerrada.id()));
        sessoes.registrarEncerramento(encerrada, registro);
        int apagadas = apagarSePuder(encerrada, registro, depois, agora);
        // Por último, depois de tudo o que pode falhar: o Redis e o evento só saem com a confirmação da transação, e
        // o savepoint da sessão não é mais desfeito depois daqui.
        estados.gravar(depois);
        eventos.publishEvent(EventosDaSessao.encerramento(encerrada, registro));
        return new Desfecho(true, false, apagadas);
    }

    private int apagarSePuder(Sessao sessao, RegistroDoEncerramento registro, EstadoDaSessao estado, Instant agora) {
        return sessao.conversaPodeSerApagada(registro, estado, agora, semAtividade)
                ? exclusao.apagarMensagens(sessao.id())
                : 0;
    }
}
