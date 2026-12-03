package br.ufg.inf.labsimulacoes.metricas.dominio;

/**
 * O recorte por sessão devolve uma linha por sessão; acima do limite, a consulta pede um filtro mais estreito, como
 * um período menor ou uma turma, em vez de devolver uma lista que a tela não consegue mostrar.
 */
public class RecorteGrandeDemais extends RuntimeException {

    private final int sessoes;
    private final int limite;

    public RecorteGrandeDemais(int sessoes, int limite) {
        super("O recorte por sessão teria " + sessoes + " sessões, e o limite é " + limite
                + ". Escolha um período menor, uma turma, uma versão ou um cenário.");
        this.sessoes = sessoes;
        this.limite = limite;
    }

    public int sessoes() {
        return sessoes;
    }

    public int limite() {
        return limite;
    }
}
