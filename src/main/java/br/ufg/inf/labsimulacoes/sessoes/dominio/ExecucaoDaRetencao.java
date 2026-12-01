package br.ufg.inf.labsimulacoes.sessoes.dominio;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;

/**
 * RNF-15: uma execução da retenção das conversas depois de vencido o prazo do RN-33, gravada mesmo quando não havia
 * nada a apagar.
 *
 * @param executadaEm quando a execução rodou
 * @param fimDaPoc o fim da POC configurado na execução, de onde veio o prazo
 * @param sessoesEncerradas sessões abertas que ficaram esquecidas e foram encerradas pela retenção, sem a nota
 * @param contadoresCalculados sessões encerradas que estavam sem os contadores e os receberam antes de terem as
 *     mensagens apagadas
 * @param mensagensApagadas perguntas da turma e respostas da IA apagadas
 * @param sessoesComFalha sessões em que a retenção falhou e que ficaram como estavam, com as mensagens, até a
 *     execução seguinte
 */
public record ExecucaoDaRetencao(
        Instant executadaEm,
        LocalDate fimDaPoc,
        int sessoesEncerradas,
        int contadoresCalculados,
        int mensagensApagadas,
        int sessoesComFalha) {

    public ExecucaoDaRetencao {
        Objects.requireNonNull(executadaEm, "executadaEm");
        Objects.requireNonNull(fimDaPoc, "fimDaPoc");
        if (sessoesEncerradas < 0 || contadoresCalculados < 0 || mensagensApagadas < 0 || sessoesComFalha < 0) {
            throw new IllegalArgumentException("As quantidades da execução da retenção não podem ser negativas");
        }
    }
}
