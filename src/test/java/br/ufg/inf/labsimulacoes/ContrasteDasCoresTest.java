package br.ufg.inf.labsimulacoes;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * RNF-08 (WCAG 2.1 AA): o contraste das cores do {@code app.css}, pela fórmula da WCAG. Texto comum precisa de 4,5:1
 * (1.4.3); a borda que identifica um campo ou uma opção e o contorno de foco, de 3:1 (1.4.11).
 */
class ContrasteDasCoresTest {

    private static String css;

    @BeforeAll
    static void lerCss() throws IOException {
        try (InputStream arquivo = ContrasteDasCoresTest.class.getResourceAsStream("/static/css/app.css")) {
            css = new String(arquivo.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    void textoTemContrasteDeTextoComum() {
        for (String cor : new String[] {"--ink", "--muted", "--blue", "--red", "--green", "--placeholder"}) {
            assertThat(contraste(token(cor), token("--white"))).as(cor + " no branco").isGreaterThanOrEqualTo(4.5);
        }
        assertThat(contraste(token("--muted"), token("--surface"))).as("--muted no --surface")
                .isGreaterThanOrEqualTo(4.5);
        assertThat(contraste(token("--white"), token("--blue"))).as("branco no botão azul").isGreaterThanOrEqualTo(4.5);
        assertThat(contraste(token("--ink"), token("--yellow"))).as("tinta no amarelo").isGreaterThanOrEqualTo(4.5);
    }

    @Test
    void bordaDosControlesTemTresParaUm() {
        assertThat(contraste(token("--borda-controle"), token("--white"))).isGreaterThanOrEqualTo(3);
        assertThat(contraste(token("--borda-controle"), token("--surface"))).isGreaterThanOrEqualTo(3);
        assertThat(css).contains("select, input, textarea { border: 1.5px solid var(--borda-controle);");
    }

    @Test
    void contornoDeFocoAparece() {
        assertThat(css).contains(":focus-visible { outline: 3px solid var(--blue);");
        assertThat(contraste(token("--blue"), token("--white"))).isGreaterThanOrEqualTo(3);
        assertThat(contraste(token("--blue"), token("--surface"))).isGreaterThanOrEqualTo(3);
        assertThat(contraste(token("--yellow"), token("--blue"))).as("foco amarelo no fundo azul")
                .isGreaterThanOrEqualTo(3);
    }

    @Test
    void formulaDaWcag() {
        assertThat(contraste("#000000", "#ffffff")).isEqualTo(21.0, org.assertj.core.data.Offset.offset(0.01));
        assertThat(contraste("#777777", "#ffffff")).isEqualTo(4.48, org.assertj.core.data.Offset.offset(0.01));
    }

    private static String token(String nome) {
        Matcher valor = Pattern.compile(Pattern.quote(nome) + ":\\s*(#[0-9a-fA-F]{6})").matcher(css);
        assertThat(valor.find()).as("o token " + nome + " existe no app.css").isTrue();
        return valor.group(1);
    }

    static double contraste(String cor, String fundo) {
        double a = luminancia(cor);
        double b = luminancia(fundo);
        return (Math.max(a, b) + 0.05) / (Math.min(a, b) + 0.05);
    }

    private static double luminancia(String hex) {
        double[] canais = new double[3];
        for (int i = 0; i < 3; i++) {
            double c = Integer.parseInt(hex.substring(1 + 2 * i, 3 + 2 * i), 16) / 255.0;
            canais[i] = c <= 0.03928 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4);
        }
        return 0.2126 * canais[0] + 0.7152 * canais[1] + 0.0722 * canais[2];
    }
}
