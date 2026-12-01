package br.ufg.inf.labsimulacoes.sessoes.aplicacao;

import br.ufg.inf.labsimulacoes.eventos.SessaoEncerrada;
import br.ufg.inf.labsimulacoes.sessoes.dominio.RegistroDoEncerramento;
import br.ufg.inf.labsimulacoes.sessoes.dominio.Sessao;

/** Os eventos de domínio que as sessões publicam para os outros módulos. */
final class EventosDaSessao {

    private EventosDaSessao() {}

    /** RF-29: o evento com os mesmos valores gravados na sessão: só ids, números e datas (RNF-01). */
    static SessaoEncerrada encerramento(Sessao encerrada, RegistroDoEncerramento registro) {
        return new SessaoEncerrada(
                encerrada.id(),
                encerrada.versaoId(),
                encerrada.turmaId(),
                encerrada.professorId(),
                registro.comNota() ? registro.nota().valor() : null,
                registro.perguntasDaTurma(),
                registro.respostasDaIa(),
                registro.duracaoEfetivaSeg(),
                registro.tempoEmPausaSeg(),
                encerrada.iniciadaEm(),
                encerrada.encerradaEm());
    }
}
