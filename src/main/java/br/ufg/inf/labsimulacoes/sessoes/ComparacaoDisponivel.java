package br.ufg.inf.labsimulacoes.sessoes;

import java.util.List;
import java.util.Objects;

/**
 * Um grupo de sessões que pode ser comparado (RN-30): a mesma versão do cenário, que define o quiz, e a mesma
 * série, com ao menos uma sessão de cada tipo.
 *
 * @param versaoId a versão do cenário aplicada em todas as sessões do grupo (RN-08)
 * @param anoSerie a série das turmas, como cadastrada
 * @param sessoesDeSimulacao as sessões com o personagem, em ordem de id; nunca vazia
 * @param sessoesDeControle as aulas expositivas, em ordem de id; nunca vazia
 */
public record ComparacaoDisponivel(
        long versaoId, String anoSerie, List<Long> sessoesDeSimulacao, List<Long> sessoesDeControle) {

    public ComparacaoDisponivel {
        Objects.requireNonNull(anoSerie, "anoSerie");
        sessoesDeSimulacao = List.copyOf(sessoesDeSimulacao);
        sessoesDeControle = List.copyOf(sessoesDeControle);
    }
}
