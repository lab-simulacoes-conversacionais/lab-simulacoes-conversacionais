package br.ufg.inf.labsimulacoes.metricas.dominio;

import java.time.ZoneId;
import java.util.List;

/**
 * Porta de leitura das tabelas de Métricas para a consulta dos indicadores (RF-31). Traz uma linha por sessão e as
 * sinalizações do filtro, sem somar nada: o cálculo é do domínio ({@link CalculoDosIndicadores}).
 */
public interface LeituraDasMetricas {

    /**
     * As sessões encerradas do filtro, com o resultado do quiz e o cenário da versão, em ordem de sessão.
     *
     * @param fuso o fuso da escola, que define os dias do período
     */
    List<SessaoMedida> sessoes(FiltroDasMetricas filtro, ZoneId fuso);

    /**
     * As sinalizações das sessões do filtro e, se o filtro aceitar ({@link FiltroDasMetricas#aceitaSinalizacaoSemSessao}),
     * as que perderam a sessão, da versão ou do cenário do filtro.
     */
    List<SinalizacaoMedida> sinalizacoes(FiltroDasMetricas filtro, ZoneId fuso);
}
