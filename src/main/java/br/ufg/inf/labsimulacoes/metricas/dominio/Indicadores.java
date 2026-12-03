package br.ufg.inf.labsimulacoes.metricas.dominio;

import java.util.Objects;

/**
 * Os indicadores de um conjunto de sessões (RF-31): os da simulação e os da aula expositiva separados, a taxa de
 * erros, que só existe na simulação, e o que ficou fora. Nenhum campo identifica professores (RN-31).
 */
public record Indicadores(
        IndicadoresDoTipo simulacao, IndicadoresDoTipo controle, TaxaDeErros taxaDeErros, ForaDasMetricas fora) {

    public Indicadores {
        Objects.requireNonNull(simulacao, "simulacao");
        Objects.requireNonNull(controle, "controle");
        Objects.requireNonNull(taxaDeErros, "taxaDeErros");
        Objects.requireNonNull(fora, "fora");
        if (simulacao.tipo() != TipoDaSessao.SIMULACAO || controle.tipo() != TipoDaSessao.CONTROLE) {
            throw new IllegalArgumentException("Os indicadores da simulação e os do controle vêm cada um no seu lado");
        }
    }
}
