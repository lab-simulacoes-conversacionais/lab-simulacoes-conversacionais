package br.ufg.inf.labsimulacoes.metricas.infraestrutura;

import br.ufg.inf.labsimulacoes.metricas.dominio.FormatoDoRelatorio;
import br.ufg.inf.labsimulacoes.metricas.dominio.GeradorDoRelatorio;
import br.ufg.inf.labsimulacoes.metricas.dominio.LinhaDoRelatorio;
import br.ufg.inf.labsimulacoes.metricas.dominio.Relatorio;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVPrinter;
import org.springframework.stereotype.Component;

/**
 * O relatório em CSV (RF-32, RNF-14): UTF-8, separado por vírgulas e com aspas conforme a RFC 4180, uma linha por
 * indicador. Os números vão com ponto decimal e sem separador de milhar, para outro programa ler sem conversão; o
 * indicador sem base fica vazio. Começa com a marca de ordem de bytes do UTF-8, para as planilhas reconhecerem os
 * acentos.
 */
@Component
class RelatorioCsv implements GeradorDoRelatorio {

    static final String[] CABECALHO = {"Seção", "Grupo", "Tipo", "Indicador", "Valor"};

    private static final char MARCA_DE_ORDEM_DE_BYTES = '﻿';

    private static final CSVFormat FORMATO = CSVFormat.RFC4180.builder().setHeader(CABECALHO).get();

    @Override
    public FormatoDoRelatorio formato() {
        return FormatoDoRelatorio.CSV;
    }

    @Override
    public byte[] gerar(Relatorio relatorio) {
        var bytes = new ByteArrayOutputStream();
        try (Writer escritor = new OutputStreamWriter(bytes, StandardCharsets.UTF_8)) {
            escritor.write(MARCA_DE_ORDEM_DE_BYTES);
            try (var csv = new CSVPrinter(escritor, FORMATO)) {
                for (LinhaDoRelatorio linha : relatorio.linhas()) {
                    csv.printRecord(linha.secao(), linha.grupo(), linha.tipo(), linha.indicador(), valor(linha.valor()));
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Falha ao escrever o relatório em CSV", e);
        }
        return bytes.toByteArray();
    }

    private static String valor(Object valor) {
        return switch (valor) {
            case null -> "";
            case BigDecimal decimal -> decimal.toPlainString();
            default -> valor.toString();
        };
    }
}
