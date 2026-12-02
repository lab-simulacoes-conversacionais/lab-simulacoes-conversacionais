package br.ufg.inf.labsimulacoes.sessoes;

import java.util.List;

/**
 * As comparações entre simulação e aula expositiva que já podem ser mostradas (RF-30, RN-30), para o painel de
 * métricas (RF-31). Só ids, a série e os tipos: nenhum texto das conversas sai por aqui (RNF-01), e nenhum dado
 * do professor, porque os indicadores não ranqueiam professores (RN-31).
 *
 * <p>Exige um usuário autenticado; quem chama decide quem vê o painel.
 */
public interface ComparacoesComControle {

    /**
     * RN-30: os grupos de mesma versão do cenário, que define o quiz, e mesma série da turma com ao menos uma
     * sessão de simulação e uma de controle. Só contam as sessões encerradas com a participação da turma
     * registrada (RN-28) e com a contagem do quiz registrada (RF-28). Sem nenhum grupo assim, a lista vem vazia e
     * a comparação não aparece.
     *
     * @return em ordem de versão e de série
     */
    List<ComparacaoDisponivel> disponiveis();
}
