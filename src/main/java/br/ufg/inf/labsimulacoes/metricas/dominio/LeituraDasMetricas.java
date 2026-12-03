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
     * Só as primeiras sessões do filtro, em ordem de sessão, sem carregar as demais: para quem tem um limite de
     * linhas e precisa saber só se ele foi passado.
     *
     * @param maximo quantas sessões, no máximo, de 1 em diante
     * @throws IllegalArgumentException se o máximo for menor que 1; na implementação com {@code @Repository}, chega
     *     traduzida pelo Spring como {@code InvalidDataAccessApiUsageException}, com ela como causa
     */
    List<SessaoMedida> sessoes(FiltroDasMetricas filtro, ZoneId fuso, int maximo);

    /**
     * As sinalizações das sessões do filtro e, se o filtro aceitar ({@link FiltroDasMetricas#aceitaSinalizacaoSemSessao}),
     * as que perderam a sessão e as de sessões que ainda não chegaram às métricas, da versão ou do cenário do filtro.
     */
    List<SinalizacaoMedida> sinalizacoes(FiltroDasMetricas filtro, ZoneId fuso);
}
