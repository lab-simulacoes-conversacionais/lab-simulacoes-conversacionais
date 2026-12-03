package br.ufg.inf.labsimulacoes.metricas.infraestrutura;

import br.ufg.inf.labsimulacoes.metricas.dominio.FormatoDoRelatorio;
import br.ufg.inf.labsimulacoes.metricas.dominio.GeradorDoRelatorio;
import br.ufg.inf.labsimulacoes.metricas.dominio.LinhaDoRelatorio;
import br.ufg.inf.labsimulacoes.metricas.dominio.Relatorio;
import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.Locale;
import org.openpdf.text.Document;
import org.openpdf.text.Element;
import org.openpdf.text.Font;
import org.openpdf.text.FontFactory;
import org.openpdf.text.PageSize;
import org.openpdf.text.Paragraph;
import org.openpdf.text.Phrase;
import org.openpdf.text.pdf.PdfPCell;
import org.openpdf.text.pdf.PdfPTable;
import org.openpdf.text.pdf.PdfWriter;
import org.springframework.stereotype.Component;

/**
 * O relatório em PDF (RF-32, RNF-14), para ler e imprimir: as mesmas linhas do CSV numa tabela, com o cabeçalho
 * repetido em cada página. Os números vão no formato brasileiro, e o indicador sem base aparece como um travessão.
 */
@Component
class RelatorioPdf implements GeradorDoRelatorio {

    static final String TITULO = "Relatório de métricas";
    static final String SEM_VALOR = "—";

    private static final String[] CABECALHO = {"Seção", "Grupo", "Tipo", "Indicador", "Valor"};
    private static final float[] LARGURAS = {3f, 2.5f, 2f, 5f, 2.5f};
    private static final Locale BRASIL = Locale.of("pt", "BR");

    private static final Font FONTE_DO_TITULO = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 14);
    private static final Font FONTE_DO_CABECALHO = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 9);
    private static final Font FONTE = FontFactory.getFont(FontFactory.HELVETICA, 9);
    private static final Color FUNDO_DO_CABECALHO = new Color(0xE8, 0xE8, 0xE8);

    @Override
    public FormatoDoRelatorio formato() {
        return FormatoDoRelatorio.PDF;
    }

    @Override
    public byte[] gerar(Relatorio relatorio) {
        var bytes = new ByteArrayOutputStream();
        var documento = new Document(PageSize.A4.rotate(), 36, 36, 36, 36);
        PdfWriter.getInstance(documento, bytes);
        documento.addTitle(TITULO);
        documento.open();
        try {
            var titulo = new Paragraph(TITULO, FONTE_DO_TITULO);
            titulo.setSpacingAfter(12);
            documento.add(titulo);
            documento.add(tabela(relatorio));
        } finally {
            documento.close();
        }
        return bytes.toByteArray();
    }

    private static PdfPTable tabela(Relatorio relatorio) {
        var tabela = new PdfPTable(LARGURAS);
        tabela.setWidthPercentage(100);
        tabela.setHeaderRows(1);
        for (String coluna : CABECALHO) {
            PdfPCell celula = celula(coluna, FONTE_DO_CABECALHO, Element.ALIGN_LEFT);
            celula.setBackgroundColor(FUNDO_DO_CABECALHO);
            tabela.addCell(celula);
        }
        for (LinhaDoRelatorio linha : relatorio.linhas()) {
            tabela.addCell(celula(linha.secao(), FONTE, Element.ALIGN_LEFT));
            tabela.addCell(celula(linha.grupo(), FONTE, Element.ALIGN_LEFT));
            tabela.addCell(celula(linha.tipo(), FONTE, Element.ALIGN_LEFT));
            tabela.addCell(celula(linha.indicador(), FONTE, Element.ALIGN_LEFT));
            tabela.addCell(celula(
                    valor(linha.valor()), FONTE, linha.valor() instanceof String ? Element.ALIGN_LEFT : Element.ALIGN_RIGHT));
        }
        return tabela;
    }

    private static PdfPCell celula(String texto, Font fonte, int alinhamento) {
        var celula = new PdfPCell(new Phrase(texto, fonte));
        celula.setHorizontalAlignment(alinhamento);
        celula.setPadding(3);
        return celula;
    }

    /** 1350.0000 vira "1.350", e 0.1667 vira "0,1667". */
    static String valor(Object valor) {
        return switch (valor) {
            case null -> SEM_VALOR;
            case BigDecimal decimal -> numero().format(decimal);
            case Long inteiro -> numero().format(inteiro);
            default -> valor.toString();
        };
    }

    /** O DecimalFormat não é seguro entre threads, então cada valor ganha o seu. */
    private static DecimalFormat numero() {
        return new DecimalFormat("#,##0.####", DecimalFormatSymbols.getInstance(BRASIL));
    }
}
