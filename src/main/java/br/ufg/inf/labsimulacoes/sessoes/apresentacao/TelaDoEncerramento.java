package br.ufg.inf.labsimulacoes.sessoes.apresentacao;

import br.ufg.inf.labsimulacoes.sessoes.dominio.NotaDeEngajamento;
import java.util.List;

/**
 * O formulário do modal de encerramento (RF-29, RN-28): a participação da turma de 1 a 5, com os rótulos do
 * RN-28, ou o encerramento sem registrá-la. Usado pelo fragmento {@code sessoes/encerramento :: formulario}.
 *
 * @param sessaoId a sessão que vai ser encerrada
 * @param notas as opções, de 1 a 5
 * @param erro a recusa do último envio, ou {@code null}
 */
record TelaDoEncerramento(long sessaoId, List<NotaDeEngajamento> notas, String erro) {

    /** A recusa de uma nota ausente, não numérica ou fora da escala. */
    static final String NOTA_OBRIGATORIA = "Escolha a participação da turma, de 1 (quase ninguém) a 5 (praticamente "
            + "todos), ou use \"Encerrar sem registrar\". A sessão continua aberta.";

    /** O modal como abre na projeção, sem nada escolhido. */
    static TelaDoEncerramento nova(long sessaoId) {
        return new TelaDoEncerramento(sessaoId, NotaDeEngajamento.todas(), null);
    }

    /** O mesmo modal, de volta com a recusa; nada foi encerrado. */
    static TelaDoEncerramento recusada(long sessaoId) {
        return new TelaDoEncerramento(sessaoId, NotaDeEngajamento.todas(), NOTA_OBRIGATORIA);
    }
}
