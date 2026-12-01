package br.ufg.inf.labsimulacoes.cenarios.dominio;

import java.util.List;

/**
 * Se o quiz conta no envio à curadoria e na aprovação (RN-26). Enquanto o autor não tiver a tela para
 * cadastrar o quiz, a exigência fica desligada, para os cenários continuarem indo à curadoria. O quiz que
 * vier é gravado e validado do mesmo jeito: cada questão nasce completa e o quiz nunca passa de dez.
 */
public enum ExigenciaDoQuiz {

    /** RN-26 inteiro: sem o quiz completo, ligado às habilidades do cenário, nada vai à curadoria. */
    OBRIGATORIO,

    /** As pendências do quiz não contam; as do RN-02 e do RN-03 continuam valendo. */
    DESLIGADA;

    public static ExigenciaDoQuiz de(boolean obrigatorio) {
        return obrigatorio ? OBRIGATORIO : DESLIGADA;
    }

    List<PendenciaDoCenario> aplicar(List<PendenciaDoCenario> pendencias) {
        return this == OBRIGATORIO ? pendencias : pendencias.stream().filter(pendencia -> !pendencia.doQuiz()).toList();
    }
}
