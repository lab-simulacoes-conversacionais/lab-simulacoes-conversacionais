package br.ufg.inf.labsimulacoes.cenarios;

import java.util.List;

/**
 * Questão do quiz de uma versão aprovada (RF-27, RN-26), para a sala projetar depois da simulação (RF-28).
 * Como a versão aprovada, não muda mais (RN-08), então a posição identifica a questão e a alternativa.
 *
 * @param numero posição da questão no quiz, a partir de 1, na ordem gravada; é por ela que a sessão registra
 *     o resultado
 * @param habilidade código BNCC que a questão avalia
 * @param alternativas as quatro alternativas, na ordem em que são projetadas
 * @param correta posição da alternativa correta, de 0 a 3
 */
public record QuestaoAprovada(int numero, String enunciado, String habilidade, List<String> alternativas, int correta) {

    public QuestaoAprovada {
        alternativas = List.copyOf(alternativas);
    }
}
