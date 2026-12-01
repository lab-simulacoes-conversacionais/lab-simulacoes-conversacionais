package br.ufg.inf.labsimulacoes.cenarios.dominio;

/**
 * A IA devolveu menos questões no formato do quiz do que o mínimo do RN-26. Nada é gravado; tentar de novo
 * pode dar certo, porque cada geração é diferente.
 */
public class QuizSugeridoInvalido extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public QuizSugeridoInvalido(int aproveitadas) {
        super("A IA sugeriu só " + aproveitadas + " questões no formato do quiz, e são precisas ao menos "
                + QuizDoCenario.MINIMO_DE_QUESTOES + " (RN-26)");
    }
}
