package br.ufg.inf.labsimulacoes.metricas.aplicacao;

import br.ufg.inf.labsimulacoes.eventos.SessaoEncerrada;
import br.ufg.inf.labsimulacoes.metricas.dominio.ContadoresDaSessao;
import br.ufg.inf.labsimulacoes.metricas.dominio.RetratoDaSessao;
import br.ufg.inf.labsimulacoes.metricas.dominio.SessoesMedidas;
import br.ufg.inf.labsimulacoes.metricas.dominio.TipoDaSessao;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

/**
 * Recebe o encerramento das sessões e o guarda nas métricas (RF-29, RF-31). Métricas não depende de Sessões: tudo
 * chega pelo evento, só com ids, números e datas.
 *
 * <p>A sessão sem a nota é guardada do mesmo jeito, com o engajamento nulo e os contadores: quem a deixa fora dos
 * indicadores é a consulta (RN-28). O professor do evento não é guardado nem registrado em log, porque os
 * indicadores não ranqueiam professores (RN-31).
 *
 * <p>O ouvinte roda depois da transação do encerramento, em outra transação. Se a gravação falhar, o evento
 * continua pendente no registro de publicação e é reprocessado quando a aplicação reiniciar; a gravação é
 * idempotente ({@link SessoesMedidas#gravar}), então a reentrega não conta duas vezes.
 */
@Component
class OuvinteDaSessaoEncerrada {

    private final SessoesMedidas sessoes;

    OuvinteDaSessaoEncerrada(SessoesMedidas sessoes) {
        this.sessoes = sessoes;
    }

    @ApplicationModuleListener
    void sessaoEncerrada(SessaoEncerrada evento) {
        sessoes.gravar(retrato(evento));
    }

    /** O retrato do momento do encerramento, que é também o momento que decide qual retrato vale. */
    static RetratoDaSessao retrato(SessaoEncerrada evento) {
        return new RetratoDaSessao(
                evento.sessaoId(),
                evento.versaoId(),
                evento.turmaId(),
                TipoDaSessao.valueOf(evento.tipo().name()),
                evento.engajamento(),
                new ContadoresDaSessao(
                        evento.perguntasDaTurma(),
                        evento.respostasDaIa(),
                        evento.duracaoEfetivaSeg(),
                        evento.tempoEmPausaSeg()),
                evento.iniciadaEm(),
                evento.encerradaEm(),
                evento.encerradaEm());
    }
}
