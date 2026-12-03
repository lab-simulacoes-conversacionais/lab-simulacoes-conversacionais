package br.ufg.inf.labsimulacoes.eventos;

import java.time.Instant;
import java.util.Objects;

/**
 * O professor encerrou a sessão (RF-29, RN-28). Publicado por Sessões na mesma transação que grava o
 * encerramento, a nota da participação e os contadores na sessão: se a transação for desfeita, o evento também
 * é. Sai uma vez por sessão, porque a encerrada não pode ser encerrada de novo (RN-19).
 *
 * <p>Os valores são um retrato do momento do encerramento. Uma resposta do personagem que termine de chegar
 * depois soma 1 em {@code respostas_ia} na sessão, mas não publica outro evento; quem precisar do total final
 * lê a sessão (Stack, seção 6).
 *
 * <p>Quem escuta: o módulo Métricas (RF-31), que guarda o retrato em {@code metrica_sessao} para o engajamento, o
 * uso, a taxa de erros (RN-29) e a comparação com a sessão de controle (RF-30, RN-30), pelo {@code tipo}. Ele não
 * guarda o {@code professorId} (RN-31). A sessão sem nota é publicada do mesmo jeito, com {@code engajamento}
 * nulo: quem escuta é que a deixa fora das métricas (RN-28).
 *
 * <p>Só ids, números, datas e o tipo da sessão, um valor fixo: nenhuma pergunta, resposta ou outro texto sai de
 * Sessões por este evento (RNF-01, RN-11).
 *
 * @param sessaoId a sessão encerrada
 * @param versaoId a versão do cenário usada na sessão
 * @param turmaId a turma da sessão
 * @param professorId o professor que conduziu e encerrou a sessão
 * @param tipo simulação ou controle (RF-30); a sessão de controle encerra com zero perguntas e respostas
 * @param engajamento a participação da turma, de 1 a 5, ou {@code null} se o professor encerrou sem registrá-la
 * @param perguntasDaTurma as perguntas aceitas na sessão, inclusive as de antes de um reinício
 * @param respostasDaIa as respostas do personagem gravadas até o encerramento
 * @param duracaoEfetivaSeg o tempo de conversa, sem as pausas, em segundos
 * @param tempoEmPausaSeg a soma das pausas, em segundos; com a duração efetiva, dá o tempo do início ao
 *     encerramento
 * @param iniciadaEm o início da sessão
 * @param encerradaEm o encerramento
 */
public record SessaoEncerrada(
        long sessaoId,
        long versaoId,
        long turmaId,
        long professorId,
        Tipo tipo,
        Integer engajamento,
        int perguntasDaTurma,
        int respostasDaIa,
        int duracaoEfetivaSeg,
        int tempoEmPausaSeg,
        Instant iniciadaEm,
        Instant encerradaEm) {

    /** O tipo da sessão encerrada, com os mesmos valores da coluna sessao.tipo (RF-30). */
    public enum Tipo {
        /** A aula com o personagem simulado pela IA. */
        SIMULACAO,
        /** A aula expositiva, sem simulação, com o mesmo quiz (RF-30). */
        CONTROLE
    }

    public SessaoEncerrada {
        Objects.requireNonNull(tipo, "tipo");
        Objects.requireNonNull(iniciadaEm, "iniciadaEm");
        Objects.requireNonNull(encerradaEm, "encerradaEm");
        if (engajamento != null && (engajamento < 1 || engajamento > 5)) {
            throw new IllegalArgumentException("O engajamento vai de 1 a 5 (RN-28), e veio " + engajamento);
        }
        if (perguntasDaTurma < 0 || respostasDaIa < 0 || duracaoEfetivaSeg < 0 || tempoEmPausaSeg < 0) {
            throw new IllegalArgumentException("Os contadores e os tempos do encerramento não podem ser negativos");
        }
    }
}
