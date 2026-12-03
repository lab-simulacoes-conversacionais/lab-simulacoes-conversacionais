package br.ufg.inf.labsimulacoes;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.offset;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * RNF-08 (WCAG 2.1 AA): o contraste das cores do {@code app.css}, pela fórmula da WCAG. Texto comum precisa de 4,5:1
 * (1.4.3); a borda que identifica um campo ou uma opção e o contorno de foco, de 3:1 (1.4.11). Os tokens são lidos só
 * do bloco {@code :root}, para um comentário ou outra regra com o mesmo nome não enganarem a leitura.
 */
class ContrasteDasCoresTest {

    private static String css;
    private static String raiz;

    @BeforeAll
    static void lerCss() throws IOException {
        try (InputStream arquivo = ContrasteDasCoresTest.class.getResourceAsStream("/static/css/app.css")) {
            css = new String(arquivo.readAllBytes(), StandardCharsets.UTF_8);
        }
        Matcher blocoDaRaiz = Pattern.compile(":root\\s*\\{([^}]*)}").matcher(css);
        assertThat(blocoDaRaiz.find()).as("o app.css tem o bloco :root").isTrue();
        raiz = blocoDaRaiz.group(1);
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

    /** Nos cabeçalhos de fundo azul, o contorno azul teria 1:1; lá ele é amarelo. */
    @Test
    void focoNosCabecalhosAzuisEAmarelo() {
        Matcher excecao = Pattern.compile("([^{}]*)\\{ outline-color: var\\(--yellow\\); }").matcher(css);
        assertThat(excecao.find()).as("a regra do foco amarelo existe").isTrue();
        for (String fundoAzul : new String[] {".section-title", ".projection-header", ".quiz-head"}) {
            assertThat(css).as(fundoAzul + " tem fundo azul")
                    .containsPattern("(?m)^" + Pattern.quote(fundoAzul) + " \\{ background: var\\(--blue\\);");
            assertThat(excecao.group(1)).as("foco amarelo em " + fundoAzul).contains(fundoAzul + " :focus-visible");
        }
    }

    /** As opções em cartão com o input escondido: a borda é o que identifica o controle (1.4.11). */
    @Test
    void opcoesComOInputEscondidoTemBordaDeControle() {
        for (String regra : new String[] {".role-options label {", ".profile-selector > label {",
            ".period-options label {", ".period-options label > span {", ".review-checklist label {",
            ".review-checklist label > span {", ".choice-card {"}) {
            Matcher declaracao = Pattern.compile("(?m)^" + Pattern.quote(regra) + "([^}]*)}").matcher(css);
            assertThat(declaracao.find()).as("a regra " + regra + " existe").isTrue();
            assertThat(declaracao.group(1)).as("borda de " + regra)
                    .contains("solid var(--borda-controle)")
                    .doesNotContain("var(--line)");
        }
    }

    @Test
    void formulaDaWcag() {
        assertThat(contraste("#000000", "#ffffff")).isEqualTo(21.0, offset(0.01));
        assertThat(contraste("#777777", "#ffffff")).isEqualTo(4.48, offset(0.01));
    }

    private static String token(String nome) {
        Matcher valor = Pattern.compile("(?<![\\w-])" + Pattern.quote(nome) + ":\\s*(#[0-9a-fA-F]+)\\s*;")
                .matcher(raiz);
        assertThat(valor.find()).as("o token " + nome + " existe no :root do app.css").isTrue();
        assertThat(valor.group(1)).as(nome + " é uma cor opaca #RRGGBB: com transparência, o contraste depende do fundo")
                .hasSize(7);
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
