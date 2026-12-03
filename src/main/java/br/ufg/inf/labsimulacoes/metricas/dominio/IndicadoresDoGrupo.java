package br.ufg.inf.labsimulacoes.metricas.dominio;

import java.util.Objects;

/**
 * Os indicadores de um grupo do recorte.
 *
 * @param id o id da sessão, da versão, do cenário ou da turma, conforme o recorte
 */
public record IndicadoresDoGrupo(Recorte recorte, long id, Indicadores indicadores) {

    public IndicadoresDoGrupo {
        Objects.requireNonNull(recorte, "recorte");
        Objects.requireNonNull(indicadores, "indicadores");
    }
}
