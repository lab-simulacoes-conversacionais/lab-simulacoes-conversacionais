package br.ufg.inf.labsimulacoes.sessoes.dominio;

import java.util.Objects;

/**
 * Uma sessão encerrada, como a comparação entre simulação e aula expositiva a vê (RN-30): só ids, o tipo e o que
 * foi registrado nela, sem nenhum texto (RNF-01).
 *
 * @param versaoId a versão do cenário, que define o quiz aplicado: o quiz da versão aprovada não muda (RN-08)
 * @param comNota se o professor registrou a participação da turma no encerramento (RN-28)
 * @param quizRegistrado se o professor registrou a contagem do quiz (RF-28)
 */
public record SessaoComparavel(
        long sessaoId, long versaoId, long turmaId, TipoDaSessao tipo, boolean comNota, boolean quizRegistrado) {

    public SessaoComparavel {
        Objects.requireNonNull(tipo, "tipo");
    }

    /**
     * RN-30: a comparação usa o engajamento e o desempenho no quiz, então só entra a sessão com os dois. A sessão
     * sem a nota da participação fica fora das métricas (RN-28), e a sem o quiz registrado não tem o que comparar.
     */
    public boolean entraNaComparacao() {
        return comNota && quizRegistrado;
    }
}
