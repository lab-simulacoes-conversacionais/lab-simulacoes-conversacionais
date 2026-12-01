package br.ufg.inf.labsimulacoes.cenarios.dominio;

import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/**
 * Questão de múltipla escolha do quiz do cenário (RF-27, RN-26): enunciado, quatro alternativas, uma
 * correta e a habilidade da BNCC que ela avalia.
 *
 * <p>A questão nasce completa, mesmo no rascunho: uma questão pela metade não tem como ser aplicada em
 * sala (RF-28). O que pode faltar no rascunho é o quiz inteiro, que conta como pendência no envio à
 * curadoria ({@link PendenciaDoCenario}).
 *
 * @param habilidade código oficial da habilidade da BNCC avaliada, que precisa estar entre as do
 *     cenário para ir à curadoria
 * @param alternativas as quatro alternativas, na ordem em que são projetadas
 * @param correta posição da alternativa correta, de 0 a 3
 */
public record QuestaoDoQuiz(String enunciado, String habilidade, List<String> alternativas, int correta) {

    public static final int NUMERO_DE_ALTERNATIVAS = 4;

    public QuestaoDoQuiz {
        enunciado = Textos.opcional(enunciado);
        if (enunciado == null) {
            throw new IllegalArgumentException("O enunciado da questão do quiz é obrigatório");
        }
        habilidade = Textos.opcional(habilidade);
        if (habilidade == null) {
            throw new IllegalArgumentException(
                    "A questão “" + enunciado + "” precisa estar ligada a uma habilidade da BNCC do cenário");
        }
        habilidade = habilidade.toUpperCase(Locale.ROOT);
        alternativas = alternativasValidas(enunciado, alternativas);
        if (correta < 0 || correta >= NUMERO_DE_ALTERNATIVAS) {
            throw new IllegalArgumentException("A questão “" + enunciado + "” precisa ter uma alternativa correta");
        }
    }

    public String alternativaCorreta() {
        return alternativas.get(correta);
    }

    /**
     * A questão em uma linha, para a comparação de versões mostrar o que mudou (RF-11), como
     * "Enunciado [EF08HI03]: (a) …; (b) … (correta); (c) …; (d) …".
     */
    String comoTexto() {
        String opcoes = IntStream.range(0, NUMERO_DE_ALTERNATIVAS)
                .mapToObj(posicao -> "(" + (char) ('a' + posicao) + ") " + alternativas.get(posicao)
                        + (posicao == correta ? " (correta)" : ""))
                .collect(Collectors.joining("; "));
        return enunciado + " [" + habilidade + "]: " + opcoes;
    }

    /** Alternativa em branco ou repetida deixaria a turma com menos de quatro opções de verdade. */
    private static List<String> alternativasValidas(String enunciado, List<String> alternativas) {
        if (alternativas == null || alternativas.size() != NUMERO_DE_ALTERNATIVAS) {
            throw new IllegalArgumentException(
                    "A questão “" + enunciado + "” precisa ter " + NUMERO_DE_ALTERNATIVAS + " alternativas");
        }
        List<String> limpas = alternativas.stream().map(Textos::opcional).toList();
        if (limpas.contains(null)) {
            throw new IllegalArgumentException(
                    "A questão “" + enunciado + "” tem alternativa em branco: preencha as " + NUMERO_DE_ALTERNATIVAS);
        }
        if (limpas.stream().map(texto -> texto.toLowerCase(Locale.ROOT)).distinct().count() != NUMERO_DE_ALTERNATIVAS) {
            throw new IllegalArgumentException("A questão “" + enunciado + "” tem alternativas repetidas");
        }
        return limpas;
    }
}
