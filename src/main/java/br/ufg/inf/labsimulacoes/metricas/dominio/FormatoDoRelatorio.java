package br.ufg.inf.labsimulacoes.metricas.dominio;

/** Os formatos abertos da exportação dos relatórios (RF-32, RNF-14). */
public enum FormatoDoRelatorio {
    /** Texto separado por vírgulas, em UTF-8. */
    CSV("text/csv;charset=UTF-8", "csv"),
    PDF("application/pdf", "pdf");

    private final String tipoDeConteudo;
    private final String extensao;

    FormatoDoRelatorio(String tipoDeConteudo, String extensao) {
        this.tipoDeConteudo = tipoDeConteudo;
        this.extensao = extensao;
    }

    /** O tipo de mídia do arquivo, como vai no cabeçalho da resposta. */
    public String tipoDeConteudo() {
        return tipoDeConteudo;
    }

    public String extensao() {
        return extensao;
    }
}
