package br.ufg.inf.labsimulacoes.metricas.aplicacao;

import br.ufg.inf.labsimulacoes.eventos.RegistroDaSessaoAtualizado;
import br.ufg.inf.labsimulacoes.metricas.dominio.ContadoresDaSessao;
import br.ufg.inf.labsimulacoes.metricas.dominio.RetratoDaSessao;
import br.ufg.inf.labsimulacoes.metricas.dominio.SessoesMedidas;
import br.ufg.inf.labsimulacoes.metricas.dominio.TipoDaSessao;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

/**
 * Recebe os contadores que mudaram depois do encerramento (RF-29, RF-31): a resposta da IA que chegou depois dele
 * e os contadores que a retenção calculou para uma sessão antiga. Grava pela mesma porta e pelo mesmo upsert do
 * {@link OuvinteDaSessaoEncerrada}, então os dois eventos podem chegar em qualquer ordem: o retrato mais novo vale,
 * e a sessão antiga, que nunca publicou o encerramento, entra na tabela por este retrato.
 *
 * <p>Roda depois da transação de quem publicou, em outra transação. Se a gravação falhar, o evento continua
 * pendente no registro de publicação e é reprocessado quando a aplicação reiniciar.
 */
@Component
class OuvinteDoRegistroDaSessao {

    private final SessoesMedidas sessoes;

    OuvinteDoRegistroDaSessao(SessoesMedidas sessoes) {
        this.sessoes = sessoes;
    }

    @ApplicationModuleListener
    void registroAtualizado(RegistroDaSessaoAtualizado evento) {
        sessoes.gravar(retrato(evento));
    }

    static RetratoDaSessao retrato(RegistroDaSessaoAtualizado evento) {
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
                evento.atualizadoEm());
    }
}
