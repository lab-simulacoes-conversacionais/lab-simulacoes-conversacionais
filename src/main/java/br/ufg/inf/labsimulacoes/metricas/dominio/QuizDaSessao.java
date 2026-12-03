package br.ufg.inf.labsimulacoes.metricas.dominio;

/**
 * O resultado do quiz de uma sessão, já somado sobre as questões aplicadas (RF-28, RN-27). A questão que não foi
 * aplicada não entra, para não se confundir com uma que ninguém respondeu.
 *
 * @param presentes os estudantes presentes, mostrados à parte do desempenho
 * @param questoes as questões aplicadas
 * @param respostas a soma das respostas de todas as questões aplicadas
 * @param acertos a soma das respostas na alternativa correta de cada questão
 */
public record QuizDaSessao(int presentes, int questoes, int respostas, int acertos) {

    public QuizDaSessao {
        if (presentes < 1 || questoes < 1) {
            throw new IllegalArgumentException(
                    "O quiz registrado tem ao menos um presente e uma questão (RF-28)");
        }
        if (respostas < 0 || acertos < 0 || acertos > respostas) {
            throw new IllegalArgumentException(
                    "Os acertos vão de zero às respostas, e vieram " + acertos + " de " + respostas);
        }
        if ((long) respostas > (long) presentes * questoes) {
            throw new IllegalArgumentException(
                    "Cada questão tem no máximo uma resposta por presente (RN-27)");
        }
    }
}
