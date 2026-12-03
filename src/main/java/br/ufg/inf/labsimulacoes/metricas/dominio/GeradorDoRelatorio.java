package br.ufg.inf.labsimulacoes.metricas.dominio;

/**
 * Escreve o relatório num formato aberto (RF-32, RNF-14). O arquivo é gerado em memória, sob demanda, e nunca é
 * guardado.
 */
public interface GeradorDoRelatorio {

    FormatoDoRelatorio formato();

    byte[] gerar(Relatorio relatorio);
}
