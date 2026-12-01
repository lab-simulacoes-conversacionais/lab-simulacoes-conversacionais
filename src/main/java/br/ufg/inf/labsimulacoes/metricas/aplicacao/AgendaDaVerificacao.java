package br.ufg.inf.labsimulacoes.metricas.aplicacao;

import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Agenda a conferência do custo diário da IA (RNF-13) a cada {@code metricas.custo.verificacao}. Os testes desligam
 * pela propriedade {@code metricas.custo.verificar-automaticamente} e chamam a conferência eles mesmos, como fazem
 * com a importação da BNCC.
 */
@Component
@ConditionalOnProperty(name = "metricas.custo.verificar-automaticamente", havingValue = "true")
class AgendaDaVerificacao {

    private static final Logger LOG = LoggerFactory.getLogger(AgendaDaVerificacao.class);

    private final VerificacaoDoCustoDiario verificacao;

    AgendaDaVerificacao(VerificacaoDoCustoDiario verificacao) {
        this.verificacao = verificacao;
    }

    /** A conferência agendada. Uma falha fica no log e a próxima conferência tenta de novo. */
    @Scheduled(fixedDelayString = "${metricas.custo.verificacao}", initialDelayString = "${metricas.custo.verificacao}")
    void verificarAgora() {
        try {
            verificacao.verificar(Instant.now());
        } catch (RuntimeException e) {
            LOG.error("Não deu para conferir o custo diário da IA", e);
        }
    }
}
