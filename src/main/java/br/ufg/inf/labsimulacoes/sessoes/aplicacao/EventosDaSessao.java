package br.ufg.inf.labsimulacoes.sessoes.aplicacao;

import br.ufg.inf.labsimulacoes.eventos.RegistroDaSessaoAtualizado;
import br.ufg.inf.labsimulacoes.eventos.SessaoEncerrada;
import br.ufg.inf.labsimulacoes.sessoes.dominio.RegistroDoEncerramento;
import br.ufg.inf.labsimulacoes.sessoes.dominio.Sessao;
import br.ufg.inf.labsimulacoes.sessoes.dominio.Sessoes;
import br.ufg.inf.labsimulacoes.sessoes.dominio.StatusDaSessao;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

/** Os eventos de domínio que as sessões publicam para os outros módulos. */
final class EventosDaSessao {

    private EventosDaSessao() {}

    /**
     * RF-29: o evento com os mesmos valores gravados na sessão: só ids, números, datas e o tipo (RNF-01). O tipo
     * do evento tem os mesmos nomes do tipo da sessão (RF-30).
     */
    static SessaoEncerrada encerramento(Sessao encerrada, RegistroDoEncerramento registro) {
        return new SessaoEncerrada(
                encerrada.id(),
                encerrada.versaoId(),
                encerrada.turmaId(),
                encerrada.professorId(),
                SessaoEncerrada.Tipo.valueOf(encerrada.tipo().name()),
                registro.comNota() ? registro.nota().valor() : null,
                registro.perguntasDaTurma(),
                registro.respostasDaIa(),
                registro.duracaoEfetivaSeg(),
                registro.tempoEmPausaSeg(),
                encerrada.iniciadaEm(),
                encerrada.encerradaEm());
    }

    /**
     * RF-29: o retrato da sessão encerrada cujos contadores acabaram de mudar, lido da linha gravada na mesma
     * transação, e não recalculado. Sem o professor (RN-31).
     *
     * <p>O momento é o da mudança, em microssegundos como o banco guarda, e sempre depois do encerramento: se o
     * relógio não tiver andado, fica um microssegundo depois, para o retrato novo valer mais que o do
     * {@link SessaoEncerrada}.
     *
     * @throws IllegalStateException se a sessão não existir, não estiver encerrada ou estiver sem os contadores
     */
    static RegistroDaSessaoAtualizado atualizacao(Sessoes sessoes, long sessaoId, Instant agora) {
        Sessao sessao = sessoes.buscar(sessaoId)
                .filter(lida -> lida.status() == StatusDaSessao.ENCERRADA)
                .orElseThrow(() -> new IllegalStateException("A sessão " + sessaoId + " não está encerrada"));
        RegistroDoEncerramento registro = sessoes.registroDoEncerramento(sessaoId)
                .orElseThrow(() -> new IllegalStateException("A sessão " + sessaoId + " está sem os contadores"));
        Instant mudanca = agora.truncatedTo(ChronoUnit.MICROS);
        if (!mudanca.isAfter(sessao.encerradaEm())) {
            mudanca = sessao.encerradaEm().plus(1, ChronoUnit.MICROS);
        }
        return new RegistroDaSessaoAtualizado(
                sessao.id(),
                sessao.versaoId(),
                sessao.turmaId(),
                SessaoEncerrada.Tipo.valueOf(sessao.tipo().name()),
                registro.comNota() ? registro.nota().valor() : null,
                registro.perguntasDaTurma(),
                registro.respostasDaIa(),
                registro.duracaoEfetivaSeg(),
                registro.tempoEmPausaSeg(),
                sessao.iniciadaEm(),
                sessao.encerradaEm(),
                mudanca);
    }
}
