package br.ufg.inf.labsimulacoes.sessoes.aplicacao;

import br.ufg.inf.labsimulacoes.cenarios.QuestaoAprovada;
import br.ufg.inf.labsimulacoes.sessoes.dominio.ResultadoDoQuiz;
import java.util.List;
import java.util.Optional;

/**
 * O quiz que a sessão aplica depois da simulação (RF-28): as questões da versão do cenário com que ela
 * começou e o resultado, se o professor já registrou.
 *
 * @param questoes na ordem de projeção, numeradas a partir de 1
 */
public record QuizDaSessao(long sessaoId, List<QuestaoAprovada> questoes, Optional<ResultadoDoQuiz> resultado) {

    public QuizDaSessao {
        questoes = List.copyOf(questoes);
    }
}
