package br.ufg.inf.labsimulacoes.sessoes.dominio;

/** RN-28: a participação da turma vai de 1 a 5; qualquer outro valor é recusado. */
public class NotaDeEngajamentoInvalida extends RuntimeException {

    public NotaDeEngajamentoInvalida(int valor) {
        super("A participação da turma vai de 1 (quase ninguém) a 5 (praticamente todos), e veio " + valor
                + " (RN-28)");
    }
}
