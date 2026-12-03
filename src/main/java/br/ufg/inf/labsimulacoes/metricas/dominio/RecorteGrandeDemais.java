package br.ufg.inf.labsimulacoes.metricas.dominio;

/**
 * O recorte por sessão devolve uma linha por sessão; acima do limite, a consulta pede um filtro mais estreito, como
 * um período menor ou uma turma, em vez de devolver uma lista que a tela não consegue mostrar. A consulta só lê uma
 * sessão a mais que o limite, então sabe que ele foi passado, mas não por quanto.
 */
public class RecorteGrandeDemais extends RuntimeException {

    private final int limite;

    public RecorteGrandeDemais(int limite) {
        super("O recorte por sessão teria mais de " + limite
                + " sessões. Escolha um período menor, uma turma, uma versão ou um cenário.");
        this.limite = limite;
    }

    public int limite() {
        return limite;
    }
}
