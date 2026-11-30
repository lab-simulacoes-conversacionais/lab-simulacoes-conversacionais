package br.ufg.inf.labsimulacoes.cenarios;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/**
 * O quiz como o editor de cenário envia (RF-27): campos indexados, como {@code quiz[0].enunciado}. Os
 * testes de tela que mandam um cenário completo à curadoria juntam estes parâmetros ao formulário.
 */
final class QuizNoFormulario {

    private QuizNoFormulario() {}

    /** O mínimo do RN-26: três questões, todas ligadas à habilidade dada, com a primeira alternativa certa. */
    static String minimo(String habilidade) {
        return IntStream.range(0, 3)
                .mapToObj(posicao -> questao(posicao, "Questão " + (posicao + 1) + "?", habilidade,
                        List.of("Certa", "Errada 1", "Errada 2", "Errada 3"), 0))
                .collect(Collectors.joining());
    }

    /** Uma questão na posição dada, já com o "&" do começo. */
    static String questao(int posicao, String enunciado, String habilidade, List<String> alternativas, int correta) {
        String prefixo = "quiz[" + posicao + "].";
        var parametros = new StringBuilder()
                .append(parametro(prefixo + "enunciado", enunciado))
                .append(parametro(prefixo + "habilidade", habilidade))
                .append(parametro(prefixo + "correta", String.valueOf(correta)));
        for (int alternativa = 0; alternativa < alternativas.size(); alternativa++) {
            parametros.append(parametro(prefixo + "alternativas[" + alternativa + "]", alternativas.get(alternativa)));
        }
        return parametros.toString();
    }

    private static String parametro(String nome, String valor) {
        return "&" + cod(nome) + "=" + cod(valor);
    }

    private static String cod(String texto) {
        return URLEncoder.encode(texto, StandardCharsets.UTF_8);
    }
}
