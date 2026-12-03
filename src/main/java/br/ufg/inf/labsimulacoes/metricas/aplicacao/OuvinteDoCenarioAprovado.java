package br.ufg.inf.labsimulacoes.metricas.aplicacao;

import br.ufg.inf.labsimulacoes.eventos.CenarioAprovado;
import br.ufg.inf.labsimulacoes.metricas.dominio.VersaoDoCenarioMedida;
import br.ufg.inf.labsimulacoes.metricas.dominio.VersoesMedidas;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

/**
 * Recebe cada versão aprovada e guarda de que cenário ela é, para o recorte por cenário (RF-31). Métricas não
 * depende de Cenários: a ligação chega pelo evento, só com ids. Toda versão aprovada passa pela aprovação da
 * curadoria, que publica o {@link CenarioAprovado}, inclusive a versão nova que tira o cenário da suspensão.
 *
 * <p>Quem aprovou não é guardado nem registrado em log (RN-31). O ouvinte roda depois da transação da aprovação, em
 * outra transação; se a gravação falhar, o evento continua pendente no registro de publicação e é reprocessado
 * quando a aplicação reiniciar.
 */
@Component
class OuvinteDoCenarioAprovado {

    private final VersoesMedidas versoes;

    OuvinteDoCenarioAprovado(VersoesMedidas versoes) {
        this.versoes = versoes;
    }

    @ApplicationModuleListener
    void cenarioAprovado(CenarioAprovado evento) {
        versoes.ligar(new VersaoDoCenarioMedida(evento.versaoId(), evento.cenarioId(), evento.ocorridoEm()));
    }
}
