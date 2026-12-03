package br.ufg.inf.labsimulacoes.metricas.dominio;

import java.util.Objects;

/**
 * Um grupo da comparação com a aula expositiva (RN-30), como a consulta o devolve: a versão e a série do grupo e a
 * comparação, ou o aviso de que há sessões de menos num dos lados para mostrá-la ({@link VisaoDasMetricas}).
 *
 * @param versaoId a versão do cenário aplicada nos dois lados
 * @param anoSerie a série, como cadastrada na primeira turma do grupo
 */
public record ComparacaoMedida(long versaoId, String anoSerie, Medicao<ComparacaoComAulaExpositiva> comparacao) {

    public ComparacaoMedida {
        Objects.requireNonNull(anoSerie, "anoSerie");
        Objects.requireNonNull(comparacao, "comparacao");
    }
}
