package br.ufg.inf.labsimulacoes.sessoes.dominio;

/**
 * A versão do cenário com que a sessão começou não tem quiz (RF-27): foi aprovada antes da E4 ou sem a
 * exigência do quiz. A versão aprovada não muda (RN-08), então o quiz só vem numa sessão com a versão nova.
 */
public class QuizIndisponivel extends RuntimeException {

    public QuizIndisponivel(long sessaoId) {
        super("A versão do cenário da sessão " + sessaoId + " não tem quiz para aplicar (RF-27)");
    }
}
