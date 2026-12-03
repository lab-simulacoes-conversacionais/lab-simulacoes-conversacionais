package br.ufg.inf.labsimulacoes.metricas.infraestrutura;

import static org.assertj.core.api.Assertions.assertThat;

import br.ufg.inf.labsimulacoes.metricas.dominio.FormatoDoRelatorio;
import br.ufg.inf.labsimulacoes.metricas.dominio.Relatorio;
import java.io.IOException;
import java.io.StringReader;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVRecord;
import org.junit.jupiter.api.Test;

/** RF-32, RNF-14: o CSV em UTF-8, com uma linha por indicador, que outro programa lê sem conversão. */
class RelatorioCsvTest {

    private final RelatorioCsv gerador = new RelatorioCsv();

    @Test
    void geraOFormatoCsv() {
        assertThat(gerador.formato()).isEqualTo(FormatoDoRelatorio.CSV);
    }

    @Test
    void comecaComAMarcaDoUtf8() {
        byte[] bytes = gerador.gerar(RelatoriosDeTeste.relatorio(FormatoDoRelatorio.CSV));

        assertThat(Arrays.copyOf(bytes, 3)).containsExactly(0xEF, 0xBB, 0xBF);
    }

    /** Cada linha do relatório vira um registro, com os acentos em UTF-8, o ponto decimal e o vazio sem base. */
    @Test
    void trazUmRegistroPorLinhaDoRelatorio() throws IOException {
        Relatorio relatorio = RelatoriosDeTeste.relatorio(FormatoDoRelatorio.CSV);

        List<CSVRecord> registros = ler(gerador.gerar(relatorio));

        assertThat(registros).hasSize(relatorio.linhas().size());
        assertThat(registros.getFirst().toList()).containsExactly(
                "Relatório", "", "", "Gerado em", "2026-12-03T14:30:00-03:00");
        assertThat(registros).extracting(CSVRecord::toList).contains(
                List.of("Total", "", "Simulação", "Engajamento médio (1 a 5)", "3.0000"),
                List.of("Total", "", "Simulação", "Duração efetiva média (s)", "1350.0000"),
                List.of("Total", "", "Simulação", "Sessões com nota", "2"),
                List.of("Total", "", "Aula expositiva", "Engajamento médio (1 a 5)", ""),
                List.of("Por turma", "Turma 42", "", "Situação",
                        "Dados insuficientes: são necessárias ao menos 3 sessões"),
                List.of("Comparação com a aula expositiva", "Versão 7 · 8º ano", "", "Situação",
                        "Dados insuficientes: são necessárias ao menos 3 sessões"));
    }

    /** O texto com vírgula vai entre aspas, e o registro continua com cinco colunas. */
    @Test
    void textoComVirgulaVaiEntreAspas() throws IOException {
        byte[] bytes = gerador.gerar(RelatoriosDeTeste.relatorio(FormatoDoRelatorio.CSV));

        assertThat(new String(bytes, StandardCharsets.UTF_8))
                .contains("\"Sinalizações confirmadas, moderadas e graves\"");
        assertThat(ler(bytes)).allSatisfy(registro -> assertThat(registro.size()).isEqualTo(5));
    }

    /** Texto que começa como fórmula ganha um apóstrofo, para a planilha não o executar. */
    @Test
    void textoQueComecaComoFormulaNaoViraFormula() {
        assertThat(RelatorioCsv.texto("=HYPERLINK(\"http://x\")")).isEqualTo("'=HYPERLINK(\"http://x\")");
        assertThat(RelatorioCsv.texto("+1")).isEqualTo("'+1");
        assertThat(RelatorioCsv.texto("-1")).isEqualTo("'-1");
        assertThat(RelatorioCsv.texto("@SUM(A1)")).isEqualTo("'@SUM(A1)");
        assertThat(RelatorioCsv.texto("\tx")).isEqualTo("'\tx");
        assertThat(RelatorioCsv.texto("\rx")).isEqualTo("'\rx");
        assertThat(RelatorioCsv.valor("=1+1")).isEqualTo("'=1+1");
    }

    @Test
    void textoComumENumerosFicamComoEstao() {
        assertThat(RelatorioCsv.texto("Versão 7 · 8º ano")).isEqualTo("Versão 7 · 8º ano");
        assertThat(RelatorioCsv.texto("")).isEmpty();
        assertThat(RelatorioCsv.valor(-3L)).isEqualTo("-3");
        assertThat(RelatorioCsv.valor(new BigDecimal("-0.5000"))).isEqualTo("-0.5000");
        assertThat(RelatorioCsv.valor(null)).isEmpty();
    }

    private static List<CSVRecord> ler(byte[] bytes) throws IOException {
        String texto = new String(bytes, StandardCharsets.UTF_8).substring(1);
        var formato = CSVFormat.RFC4180.builder().setHeader().setSkipHeaderRecord(true).get();
        try (var parser = formato.parse(new StringReader(texto))) {
            assertThat(parser.getHeaderNames()).containsExactly(RelatorioCsv.CABECALHO);
            return parser.getRecords();
        }
    }
}
