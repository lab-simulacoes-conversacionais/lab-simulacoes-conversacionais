package br.ufg.inf.labsimulacoes.metricas.dominio;

import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/**
 * Uma sessão encerrada, como as métricas a veem: só ids, o tipo, números e a data (RNF-01). Não tem o professor:
 * os indicadores são agregados por turma e não ranqueiam professores (RN-31).
 *
 * @param versaoId a versão do cenário aplicada, que define o quiz (RN-08)
 * @param cenarioId o cenário da versão, ou {@link #CENARIO_DESCONHECIDO} se a aprovação da versão ainda não chegou às
 *     métricas
 * @param engajamento a participação da turma, de 1 a 5, ou {@code null} se o professor não a registrou (RN-28)
 * @param contadores os contadores do encerramento, ou {@code null} na sessão encerrada antes do RF-29
 * @param quiz o resultado do quiz, ou {@code null} se ele não foi registrado (RF-28)
 * @param encerradaEm o encerramento, que situa a sessão no período
 */
public record SessaoMedida(
        long sessaoId,
        long versaoId,
        long cenarioId,
        long turmaId,
        TipoDaSessao tipo,
        Integer engajamento,
        ContadoresDaSessao contadores,
        QuizDaSessao quiz,
        Instant encerradaEm) {

    /**
     * O cenário da sessão cuja versão ainda não está em metrica_versao, porque a aprovação dela ainda não chegou às
     * métricas. A sessão não some: no recorte por cenário, ela fica neste grupo, que nenhum cenário real usa.
     */
    public static final long CENARIO_DESCONHECIDO = 0;

    public SessaoMedida {
        Objects.requireNonNull(tipo, "tipo");
        Objects.requireNonNull(encerradaEm, "encerradaEm");
        if (engajamento != null && (engajamento < 1 || engajamento > 5)) {
            throw new IllegalArgumentException("O engajamento vai de 1 a 5 (RN-28), e veio " + engajamento);
        }
    }

    public Optional<ContadoresDaSessao> contadoresRegistrados() {
        return Optional.ofNullable(contadores);
    }

    public Optional<QuizDaSessao> quizRegistrado() {
        return Optional.ofNullable(quiz);
    }
}
