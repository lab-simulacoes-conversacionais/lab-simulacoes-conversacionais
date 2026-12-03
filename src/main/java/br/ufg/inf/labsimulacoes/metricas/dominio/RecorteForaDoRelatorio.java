package br.ufg.inf.labsimulacoes.metricas.dominio;

/** O relatório exportado é agregado (RF-32, RN-31): não traz uma linha por sessão, como o recorte por sessão do painel. */
public class RecorteForaDoRelatorio extends RuntimeException {

    public RecorteForaDoRelatorio() {
        super("O relatório exportado é agregado e não aceita o recorte por sessão."
                + " Escolha o recorte por versão, por cenário ou por turma.");
    }
}
