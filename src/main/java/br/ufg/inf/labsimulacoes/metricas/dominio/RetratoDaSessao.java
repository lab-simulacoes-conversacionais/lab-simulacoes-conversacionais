package br.ufg.inf.labsimulacoes.metricas.dominio;

import java.time.Instant;
import java.util.Objects;

/**
 * O que Métricas guarda de uma sessão encerrada, como chegou num evento de Sessões. Só ids, o tipo, números e datas
 * (RNF-01); não tem o professor, porque os indicadores não ranqueiam professores (RN-31).
 *
 * @param engajamento a participação da turma, de 1 a 5, ou {@code null} sem a nota; a sessão é guardada do mesmo
 *     jeito, e a exclusão do RN-28 fica na consulta ({@link SessaoMedida#entraNasMetricas()})
 * @param contadores os contadores do encerramento, ou {@code null} na sessão encerrada antes do RF-29
 * @param atualizadoEm o momento do retrato, que decide qual vale quando dois chegam para a mesma sessão
 */
public record RetratoDaSessao(
        long sessaoId,
        long versaoId,
        long turmaId,
        TipoDaSessao tipo,
        Integer engajamento,
        ContadoresDaSessao contadores,
        Instant iniciadaEm,
        Instant encerradaEm,
        Instant atualizadoEm) {

    public RetratoDaSessao {
        Objects.requireNonNull(tipo, "tipo");
        Objects.requireNonNull(iniciadaEm, "iniciadaEm");
        Objects.requireNonNull(encerradaEm, "encerradaEm");
        Objects.requireNonNull(atualizadoEm, "atualizadoEm");
        if (engajamento != null && (engajamento < 1 || engajamento > 5)) {
            throw new IllegalArgumentException("O engajamento vai de 1 a 5 (RN-28), e veio " + engajamento);
        }
    }
}
