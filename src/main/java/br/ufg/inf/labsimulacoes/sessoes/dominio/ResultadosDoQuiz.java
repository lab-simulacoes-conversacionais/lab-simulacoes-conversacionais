package br.ufg.inf.labsimulacoes.sessoes.dominio;

import java.time.Instant;
import java.util.Optional;

/**
 * Porta de persistência do resultado do quiz de cada sessão (RF-28): os presentes ficam na sessão e a
 * contagem por alternativa em resultado_quiz. Sobrevive à exclusão das conversas, porque alimenta as
 * métricas (RN-33, RF-31).
 */
public interface ResultadosDoQuiz {

    /**
     * Grava o resultado no lugar do anterior, se houver: o professor pode corrigir uma contagem.
     *
     * @param versaoId a versão do cenário da sessão, que tem o quiz aplicado
     */
    void registrar(long sessaoId, long versaoId, ResultadoDoQuiz resultado, Instant em);

    /** Vazio enquanto o professor não registrou o quiz. */
    Optional<ResultadoDoQuiz> buscar(long sessaoId);

    /**
     * RF-31: o momento do registro gravado, para o registro seguinte da mesma sessão vir sempre depois dele. Vazio
     * enquanto o professor não registrou o quiz.
     */
    Optional<Instant> registradoEm(long sessaoId);
}
