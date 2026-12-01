package br.ufg.inf.labsimulacoes.sessoes.aplicacao;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Agenda a retenção das conversas (RN-33, RNF-15) em {@code sessoes.retencao.agenda}, uma vez por dia de madrugada,
 * no fuso da escola. Os testes desligam pela propriedade {@code sessoes.retencao.executar-automaticamente} e chamam a
 * retenção eles mesmos.
 */
@Component
@ConditionalOnProperty(name = "sessoes.retencao.executar-automaticamente", havingValue = "true")
class AgendaDaRetencao {

    private static final Logger LOG = LoggerFactory.getLogger(AgendaDaRetencao.class);

    private final RetencaoDasConversas retencao;
    private final Relogio relogio;

    AgendaDaRetencao(RetencaoDasConversas retencao, Relogio relogio) {
        this.retencao = retencao;
        this.relogio = relogio;
    }

    /** A execução agendada. Uma falha fica no log, nada é apagado, e a execução do dia seguinte tenta de novo. */
    @Scheduled(cron = "${sessoes.retencao.agenda}", zone = "${sessoes.retencao.fuso}")
    void executarAgora() {
        try {
            retencao.executar(relogio.agora());
        } catch (RuntimeException e) {
            LOG.error("Não deu para executar a retenção das conversas (RN-33)", e);
        }
    }
}
