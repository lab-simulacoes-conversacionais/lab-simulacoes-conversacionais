package br.ufg.inf.labsimulacoes.metricas.dominio;

import java.time.Instant;
import java.util.Objects;

/**
 * A versão aprovada de um cenário, como Métricas guarda para o recorte por cenário (RF-31): os eventos de Sessões e
 * da Auditoria trazem só a versão. Só os ids e a data; sem o título nem nenhum texto do cenário (RNF-01), e sem quem
 * aprovou (RN-31). A versão aprovada não muda (RN-08), então a ligação também não.
 */
public record VersaoDoCenarioMedida(long versaoId, long cenarioId, Instant aprovadaEm) {

    public VersaoDoCenarioMedida {
        Objects.requireNonNull(aprovadaEm, "aprovadaEm");
    }
}
