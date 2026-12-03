package br.ufg.inf.labsimulacoes.metricas.dominio;

import java.time.Instant;
import java.util.Objects;

/**
 * O resultado do quiz de uma sessão como chegou de Sessões, já somado sobre as questões aplicadas (RF-28, RF-31).
 * Pode chegar antes de a sessão ser encerrada; só entra nos indicadores com a sessão encerrada.
 *
 * @param registradoEm o momento do registro, que decide qual retrato vale quando dois chegam para a mesma sessão
 */
public record RegistroDoQuiz(long sessaoId, QuizDaSessao quiz, Instant registradoEm) {

    public RegistroDoQuiz {
        Objects.requireNonNull(quiz, "quiz");
        Objects.requireNonNull(registradoEm, "registradoEm");
    }
}
