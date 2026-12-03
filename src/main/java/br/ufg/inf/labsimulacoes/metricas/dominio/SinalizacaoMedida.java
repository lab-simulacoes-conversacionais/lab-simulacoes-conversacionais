package br.ufg.inf.labsimulacoes.metricas.dominio;

import java.util.Objects;

/**
 * Uma sinalização de erro numa resposta da IA, como a taxa de erros a vê (RN-29): só ids e códigos, sem a
 * pergunta, a resposta nem a justificativa (RNF-01).
 *
 * <p>Cada sinalização conta por si: uma resposta sinalizada por duas pessoas e confirmada nas duas conta duas
 * vezes, porque a RN-29 fala em sinalizações (limitação conhecida, falha M2 da #40).
 *
 * @param sessaoId a sessão em que a resposta saiu, ou {@code null} se a referência se perdeu
 * @param versaoId a versão do cenário em que a resposta saiu
 * @param gravidadeFinal a gravidade dada na triagem, só na confirmada; a percebida não vale aqui (RN-22)
 * @param sessaoAindaNaoMedida a sessão é conhecida, mas ainda não chegou às métricas: está em andamento, como na
 *     sinalização feita durante a aula, ou o encerramento ainda não foi processado. Não se sabe a turma nem o dia dela
 */
public record SinalizacaoMedida(
        long sinalizacaoId,
        Long sessaoId,
        long versaoId,
        Situacao situacao,
        Gravidade gravidadeFinal,
        boolean sessaoAindaNaoMedida) {

    /** A situação da triagem (RF-24). A triagem acontece uma vez só, e não volta para pendente. */
    public enum Situacao {
        PENDENTE,
        CONFIRMADA,
        DESCARTADA
    }

    /** A gravidade da sinalização (RN-22). */
    public enum Gravidade {
        LEVE,
        MODERADA,
        GRAVE
    }

    public SinalizacaoMedida {
        Objects.requireNonNull(situacao, "situacao");
        if ((situacao == Situacao.CONFIRMADA) != (gravidadeFinal != null)) {
            throw new IllegalArgumentException("Só a sinalização confirmada tem gravidade final");
        }
        if (sessaoAindaNaoMedida && sessaoId == null) {
            throw new IllegalArgumentException("Só a sinalização com a sessão conhecida tem a sessão ainda não medida");
        }
    }

    /** A sinalização de uma sessão que já está nas métricas, ou que perdeu a sessão. */
    public SinalizacaoMedida(
            long sinalizacaoId, Long sessaoId, long versaoId, Situacao situacao, Gravidade gravidadeFinal) {
        this(sinalizacaoId, sessaoId, versaoId, situacao, gravidadeFinal, false);
    }

    /**
     * RN-29: entra no numerador da taxa a sinalização confirmada com gravidade final moderada ou grave. A
     * descartada, a pendente e a confirmada como leve ficam de fora.
     */
    public boolean contaNaTaxaDeErros() {
        return situacao == Situacao.CONFIRMADA && gravidadeFinal != Gravidade.LEVE;
    }

    public boolean pendente() {
        return situacao == Situacao.PENDENTE;
    }
}
