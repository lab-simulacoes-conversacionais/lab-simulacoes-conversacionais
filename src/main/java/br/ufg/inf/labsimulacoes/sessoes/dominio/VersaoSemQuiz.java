package br.ufg.inf.labsimulacoes.sessoes.dominio;

/**
 * RF-30, RN-30: a sessão de controle existe para aplicar o mesmo quiz da simulação, então só começa com uma
 * versão do cenário que tenha quiz.
 */
public class VersaoSemQuiz extends RuntimeException {

    public VersaoSemQuiz(long versaoId) {
        super("A versão " + versaoId + " do cenário não tem quiz para a sessão de controle aplicar (RF-30)");
    }
}
