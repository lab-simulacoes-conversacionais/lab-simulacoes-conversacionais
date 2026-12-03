package br.ufg.inf.labsimulacoes.metricas.infraestrutura;

import static org.assertj.core.api.Assertions.assertThat;

import br.ufg.inf.labsimulacoes.metricas.dominio.FormatoDoRelatorio;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import org.junit.jupiter.api.Test;
import org.openpdf.text.pdf.PdfReader;
import org.openpdf.text.pdf.parser.PdfTextExtractor;

/** RF-32, RNF-14: o PDF com as mesmas linhas do relatório, em formato brasileiro, para ler e imprimir. */
class RelatorioPdfTest {

    private final RelatorioPdf gerador = new RelatorioPdf();

    @Test
    void geraOFormatoPdf() {
        assertThat(gerador.formato()).isEqualTo(FormatoDoRelatorio.PDF);
    }

    @Test
    void arquivoEUmPdf() {
        byte[] bytes = gerador.gerar(RelatoriosDeTeste.relatorio(FormatoDoRelatorio.PDF));

        assertThat(new String(Arrays.copyOf(bytes, 5), StandardCharsets.US_ASCII)).isEqualTo("%PDF-");
    }

    @Test
    void trazOTituloEAsLinhasDoRelatorio() throws IOException {
        String texto = texto(gerador.gerar(RelatoriosDeTeste.relatorio(FormatoDoRelatorio.PDF)));

        assertThat(texto).contains(
                RelatorioPdf.TITULO,
                "Gerado em",
                "2026-12-03T14:30:00-03:00",
                "Engajamento médio (1 a 5)",
                "Simulação",
                "Aula expositiva",
                "1.350",
                "Turma 42",
                "Versão 7 · 8º ano",
                "Dados insuficientes");
    }

    @Test
    void valoresVaoNoFormatoBrasileiro() {
        assertThat(RelatorioPdf.valor(new BigDecimal("1350.0000"))).isEqualTo("1.350");
        assertThat(RelatorioPdf.valor(new BigDecimal("0.1667"))).isEqualTo("0,1667");
        assertThat(RelatorioPdf.valor(12_000L)).isEqualTo("12.000");
        assertThat(RelatorioPdf.valor("Turma")).isEqualTo("Turma");
        assertThat(RelatorioPdf.valor(null)).isEqualTo(RelatorioPdf.SEM_VALOR);
    }

    private static String texto(byte[] pdf) throws IOException {
        var leitor = new PdfReader(pdf);
        try {
            var extrator = new PdfTextExtractor(leitor);
            var texto = new StringBuilder();
            for (int pagina = 1; pagina <= leitor.getNumberOfPages(); pagina++) {
                texto.append(extrator.getTextFromPage(pagina)).append('\n');
            }
            return texto.toString();
        } finally {
            leitor.close();
        }
    }
}
