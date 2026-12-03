package br.ufg.inf.labsimulacoes.eventos;

import java.time.Instant;
import java.util.Objects;

/**
 * Os contadores de uma sessão já encerrada mudaram (RF-29, RN-28). Publicado por Sessões na mesma transação da
 * mudança, em dois casos:
 *
 * <ul>
 *   <li>a resposta do personagem que terminou de chegar depois do encerramento somou 1 em {@code respostas_ia};
 *   <li>a retenção calculou os contadores de uma sessão encerrada antes do RF-29, que não os tinha; essa sessão
 *       nunca publicou o {@link SessaoEncerrada}.
 * </ul>
 *
 * <p>É um retrato completo da sessão depois da mudança, com os valores lidos da linha gravada, e não um
 * incremento: entregue de novo ou fora de ordem, não conta duas vezes. O {@code atualizadoEm} é sempre depois do
 * {@code encerradaEm}, e decide qual retrato vale quando ele e o {@link SessaoEncerrada} chegam para a mesma
 * sessão.
 *
 * <p>Quem escuta: o módulo Métricas (RF-31), que guarda o retrato em {@code metrica_sessao}, para a taxa de erros
 * (RN-29) contar as respostas que de fato foram gravadas.
 *
 * <p>Só ids, números, datas e o tipo, um valor fixo; sem o professor, que as métricas não guardam (RN-31), e sem
 * nenhum texto (RNF-01).
 *
 * @param tipo simulação ou controle (RF-30)
 * @param engajamento a participação da turma, de 1 a 5, ou {@code null} sem a nota
 * @param atualizadoEm o momento da mudança, sempre depois do encerramento
 */
public record RegistroDaSessaoAtualizado(
        long sessaoId,
        long versaoId,
        long turmaId,
        SessaoEncerrada.Tipo tipo,
        Integer engajamento,
        int perguntasDaTurma,
        int respostasDaIa,
        int duracaoEfetivaSeg,
        int tempoEmPausaSeg,
        Instant iniciadaEm,
        Instant encerradaEm,
        Instant atualizadoEm) {

    public RegistroDaSessaoAtualizado {
        Objects.requireNonNull(tipo, "tipo");
        Objects.requireNonNull(iniciadaEm, "iniciadaEm");
        Objects.requireNonNull(encerradaEm, "encerradaEm");
        Objects.requireNonNull(atualizadoEm, "atualizadoEm");
        if (engajamento != null && (engajamento < 1 || engajamento > 5)) {
            throw new IllegalArgumentException("O engajamento vai de 1 a 5 (RN-28), e veio " + engajamento);
        }
        if (perguntasDaTurma < 0 || respostasDaIa < 0 || duracaoEfetivaSeg < 0 || tempoEmPausaSeg < 0) {
            throw new IllegalArgumentException("Os contadores e os tempos da sessão não podem ser negativos");
        }
        if (!atualizadoEm.isAfter(encerradaEm)) {
            throw new IllegalArgumentException(
                    "A atualização vem depois do encerramento: " + atualizadoEm + " e " + encerradaEm);
        }
    }
}
