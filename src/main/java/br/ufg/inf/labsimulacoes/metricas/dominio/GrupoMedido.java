package br.ufg.inf.labsimulacoes.metricas.dominio;

import java.util.Objects;

/**
 * Um grupo do recorte, como a consulta o devolve: quem é o grupo e os indicadores dele, ou o aviso de que há sessões
 * de menos para mostrá-los ({@link VisaoDasMetricas}).
 *
 * @param id o id da sessão, da versão, do cenário ou da turma, conforme o recorte
 */
public record GrupoMedido(Recorte recorte, long id, Medicao<Indicadores> indicadores) {

    public GrupoMedido {
        Objects.requireNonNull(recorte, "recorte");
        Objects.requireNonNull(indicadores, "indicadores");
    }
}
