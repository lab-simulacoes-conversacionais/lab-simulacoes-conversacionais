package br.ufg.inf.labsimulacoes.metricas.dominio;

/** Porta de persistência das sessões que as métricas medem (RF-31). A implementação fica na infraestrutura. */
public interface SessoesMedidas {

    /**
     * Grava o retrato da sessão, pela chave da sessão, sem somar nada: o mesmo retrato gravado duas vezes deixa a
     * linha igual. Os ouvintes recebem cada evento ao menos uma vez, e um reprocessado pode chegar fora de ordem.
     *
     * <p>Os contadores de uma sessão só crescem, então o retrato só substitui o gravado se for mais novo, ou do
     * mesmo instante sem diminuir nenhum contador. Um valor nulo do retrato, a nota ou os contadores, nunca apaga
     * um valor já gravado.
     *
     * @return {@code true} se o retrato foi gravado; {@code false} se o gravado já valia mais
     */
    boolean gravar(RetratoDaSessao retrato);
}
