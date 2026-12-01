package br.ufg.inf.labsimulacoes.sessoes.aplicacao;

import br.ufg.inf.labsimulacoes.sessoes.dominio.EstadoDaSessao;
import br.ufg.inf.labsimulacoes.sessoes.dominio.ExclusaoDasConversas;
import br.ufg.inf.labsimulacoes.sessoes.dominio.HistoricoDaSessao;
import br.ufg.inf.labsimulacoes.sessoes.dominio.RegistroDoEncerramento;
import br.ufg.inf.labsimulacoes.sessoes.dominio.Sessao;
import br.ufg.inf.labsimulacoes.sessoes.dominio.SessaoNaoEncontrada;
import br.ufg.inf.labsimulacoes.sessoes.dominio.Sessoes;
import br.ufg.inf.labsimulacoes.sessoes.dominio.StatusDaSessao;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import org.springframework.beans.factory.annotation.Value;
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
     * @param contadoresCalculados se a sessão encerrada estava sem os contadores e os recebeu
     * @param mensagensApagadas quantas mensagens da sessão foram apagadas
     */
    record Desfecho(boolean contadoresCalculados, int mensagensApagadas) {

        static final Desfecho NADA = new Desfecho(false, 0);
    }

    private final Sessoes sessoes;
    private final ExclusaoDasConversas exclusao;
    private final Duration semAtividade;

    /**
     * @param semAtividade por quanto tempo, no mínimo, a sessão precisa estar sem nenhum registro para a conversa dela
     *     ser apagada; bem mais que o tempo de uma resposta da IA
     */
    RetencaoDaSessao(
            Sessoes sessoes,
            ExclusaoDasConversas exclusao,
            @Value("${sessoes.retencao.sem-atividade}") Duration semAtividade) {
        this.sessoes = sessoes;
        this.exclusao = exclusao;
        this.semAtividade = Objects.requireNonNull(semAtividade, "semAtividade");
    }

    /**
     * Calcula os contadores da sessão encerrada que está sem eles, a partir das mensagens e dos eventos, e então apaga
     * as mensagens dela, se o domínio liberar ({@link Sessao#conversaPodeSerApagada}). A sessão aberta fica como está.
     *
     * @throws SessaoNaoEncontrada se a sessão não existir mais
     */
    Desfecho conferir(long sessaoId, Instant agora) {
        Sessao sessao = sessoes.buscarParaAlterar(sessaoId).orElseThrow(() -> new SessaoNaoEncontrada(sessaoId));
        if (sessao.status() != StatusDaSessao.ENCERRADA) {
            return Desfecho.NADA;
        }
        HistoricoDaSessao historico = sessoes.historico(sessaoId, EstadoDaSessao.MENSAGENS_GUARDADAS)
                .orElseThrow(() -> new SessaoNaoEncontrada(sessaoId));
        RegistroDoEncerramento registro = sessoes.registroDoEncerramento(sessaoId).orElse(null);
        boolean calculados = false;
        if (registro == null) {
            registro = RegistroDoEncerramento.refazer(historico, sessoes.contarRespostasDaIa(sessaoId));
            calculados = exclusao.completarContadores(sessaoId, registro);
        }
        EstadoDaSessao estado = EstadoDaSessao.reconstruir(historico);
        int apagadas = sessao.conversaPodeSerApagada(registro, estado, agora, semAtividade)
                ? exclusao.apagarMensagens(sessaoId)
                : 0;
        return new Desfecho(calculados, apagadas);
    }
}
