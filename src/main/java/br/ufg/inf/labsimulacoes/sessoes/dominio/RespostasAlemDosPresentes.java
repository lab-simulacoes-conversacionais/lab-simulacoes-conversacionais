package br.ufg.inf.labsimulacoes.sessoes.dominio;

/** RN-27: a soma das respostas de uma questão não pode passar do número de presentes. */
public class RespostasAlemDosPresentes extends RuntimeException {

    private final int questao;

    public RespostasAlemDosPresentes(int questao, long respostas, int presentes) {
        super("A questão " + questao + " tem " + respostas + " respostas, mais que os " + presentes
                + " presentes (RN-27)");
        this.questao = questao;
    }

    /** Para a tela apontar a questão a corrigir. */
    public int questao() {
        return questao;
    }
}
