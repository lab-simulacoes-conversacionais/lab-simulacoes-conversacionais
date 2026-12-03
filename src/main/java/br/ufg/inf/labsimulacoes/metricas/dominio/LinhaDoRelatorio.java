package br.ufg.inf.labsimulacoes.metricas.dominio;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * Uma linha do relatório exportado (RF-32), no formato longo: cada linha traz um indicador de um conjunto. Assim o CSV
 * e o PDF têm sempre as mesmas cinco colunas, mesmo com conjuntos insuficientes e com a comparação.
 *
 * @param secao a parte do relatório, como o total, um recorte ou a comparação
 * @param grupo quem é o grupo na seção, como "Versão 12"; vazio no total
 * @param tipo o tipo das sessões, como "Simulação"; vazio quando o indicador não é de um tipo só
 * @param indicador o nome do indicador
 * @param valor um {@link Long}, um {@link BigDecimal} ou um texto; {@code null} quando o indicador não tem base, como
 *     uma média sem nenhuma sessão, que não vale zero
 */
public record LinhaDoRelatorio(String secao, String grupo, String tipo, String indicador, Object valor) {

    public LinhaDoRelatorio {
        Objects.requireNonNull(secao, "secao");
        Objects.requireNonNull(grupo, "grupo");
        Objects.requireNonNull(tipo, "tipo");
        Objects.requireNonNull(indicador, "indicador");
        if (valor != null && !(valor instanceof Long || valor instanceof BigDecimal || valor instanceof String)) {
            throw new IllegalArgumentException("O valor da linha é um Long, um BigDecimal ou um texto: " + valor);
        }
    }
}
