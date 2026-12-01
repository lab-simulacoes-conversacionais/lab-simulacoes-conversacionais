package br.ufg.inf.labsimulacoes.ia;

import java.util.List;

/**
 * Uma questão do quiz como a IA devolveu (RF-27). Nada aqui garante o formato do RN-26: a IA pode
 * errar o número de alternativas, a posição da correta ou a habilidade, e quem chama confere cada
 * questão antes de pôr no rascunho.
 *
 * @param habilidade código BNCC que a questão avalia, como a IA escreveu
 * @param alternativas na ordem em que a IA escreveu; uma alternativa ausente vira texto vazio, para a
 *     posição da correta não mudar
 * @param correta posição da alternativa correta, a partir de 0
 */
public record QuestaoSugerida(String enunciado, String habilidade, List<String> alternativas, Integer correta) {

    public QuestaoSugerida {
        enunciado = Textos.opcional(enunciado);
        habilidade = Textos.opcional(habilidade);
        alternativas = alternativas == null
                ? List.of()
                : alternativas.stream().map(texto -> texto == null ? "" : texto.strip()).toList();
    }
}
