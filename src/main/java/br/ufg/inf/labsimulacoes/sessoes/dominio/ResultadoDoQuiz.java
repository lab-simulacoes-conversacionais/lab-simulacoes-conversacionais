package br.ufg.inf.labsimulacoes.sessoes.dominio;

import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * O que o professor registra depois de aplicar o quiz em sala (RF-28): quantos estudantes estavam presentes
 * e a contagem por alternativa das questões aplicadas. Não há nenhum dado de estudante (RN-27, RNF-01).
 *
 * <p>Uma questão que não chegou a ser aplicada fica de fora, para não se confundir com uma questão que
 * ninguém respondeu. A soma das respostas de uma questão nunca passa dos presentes (RN-27).
 *
 * @param presentes informado por sessão, porque a turma não tem lista de estudantes (RN-32)
 * @param questoes as questões aplicadas, em ordem e sem repetir
 */
public record ResultadoDoQuiz(int presentes, List<RespostasDaQuestao> questoes) {

    public ResultadoDoQuiz {
        if (presentes < 1) {
            throw new IllegalArgumentException("Informe quantos estudantes estavam presentes na aplicação do quiz");
        }
        if (questoes == null || questoes.isEmpty()) {
            throw new IllegalArgumentException("Informe a contagem de ao menos uma questão do quiz");
        }
        if (questoes.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException("Uma das questões do quiz veio sem contagem");
        }
        questoes = questoes.stream().sorted(Comparator.comparingInt(RespostasDaQuestao::questao)).toList();
        for (int posicao = 1; posicao < questoes.size(); posicao++) {
            if (questoes.get(posicao).questao() == questoes.get(posicao - 1).questao()) {
                throw new IllegalArgumentException(
                        "A questão " + questoes.get(posicao).questao() + " foi informada mais de uma vez");
            }
        }
        for (RespostasDaQuestao respostas : questoes) {
            if (respostas.total() > presentes) {
                throw new RespostasAlemDosPresentes(respostas.questao(), respostas.total(), presentes);
            }
        }
    }

    /**
     * Confere as questões com o quiz da versão da sessão.
     *
     * @param questoesDoQuiz quantas questões o quiz tem
     * @throws IllegalArgumentException se alguma questão não existir no quiz
     */
    public void conferirCom(int questoesDoQuiz) {
        Optional<RespostasDaQuestao> fora = questoes.stream()
                .filter(respostas -> respostas.questao() > questoesDoQuiz)
                .findFirst();
        if (fora.isPresent()) {
            throw new IllegalArgumentException("O quiz desta sessão tem " + questoesDoQuiz
                    + " questões, e não existe a questão " + fora.get().questao());
        }
    }

    public Optional<RespostasDaQuestao> daQuestao(int questao) {
        return questoes.stream().filter(respostas -> respostas.questao() == questao).findFirst();
    }
}
