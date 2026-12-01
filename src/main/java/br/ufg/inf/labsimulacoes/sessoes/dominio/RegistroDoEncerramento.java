package br.ufg.inf.labsimulacoes.sessoes.dominio;

import java.time.Duration;
import java.util.Objects;

/**
 * RN-28, RF-29: o que fica gravado na sessão quando ela é encerrada. A nota da participação é a do professor; os
 * contadores e os tempos o sistema calcula sozinho. Ficam na sessão para as métricas sobreviverem à exclusão das
 * conversas (RN-33, Stack, seção 6).
 *
 * <p>Os tempos são em segundos inteiros. O tempo total, do início ao encerramento, e o tempo em pausa são
 * truncados uma vez cada, e a duração efetiva é a diferença entre eles; assim duração efetiva + tempo em pausa é
 * exatamente o total, sem um segundo sobrando ou faltando por arredondamento.
 *
 * @param nota a participação da turma, ou {@code null} se o professor encerrou sem registrá-la; então a sessão
 *     não entra nas métricas
 * @param perguntasDaTurma todas as perguntas aceitas na sessão, inclusive as de antes de um reinício (RN-19)
 * @param respostasDaIa todas as respostas do personagem gravadas na sessão
 * @param duracaoEfetivaSeg o tempo de conversa, sem as pausas
 * @param tempoEmPausaSeg a soma das pausas, inclusive a que estava aberta no encerramento
 */
public record RegistroDoEncerramento(
        NotaDeEngajamento nota,
        int perguntasDaTurma,
        int respostasDaIa,
        int duracaoEfetivaSeg,
        int tempoEmPausaSeg) {

    public RegistroDoEncerramento {
        if (perguntasDaTurma < 0 || respostasDaIa < 0 || duracaoEfetivaSeg < 0 || tempoEmPausaSeg < 0) {
            throw new IllegalArgumentException("Os contadores e os tempos do encerramento não podem ser negativos");
        }
    }

    /**
     * Calcula o registro da sessão que acabou de ser encerrada. As perguntas vêm do estado, que as conta desde o
     * início da sessão; o tempo em pausa também, já com a pausa aberta fechada no encerramento.
     *
     * <p>Se o relógio tiver voltado e o encerramento ficar antes do início, o total é zero; o tempo em pausa
     * nunca passa do total.
     *
     * @param encerrada a sessão já encerrada, com a data do encerramento
     * @param estado o estado da mesma sessão, já encerrado ({@link EstadoDaSessao#encerrar})
     * @param nota a participação da turma, ou {@code null} se o professor não a registrou
     * @param respostasDaIa as respostas do personagem gravadas na sessão
     * @throws IllegalArgumentException se a sessão ou o estado não estiverem encerrados, ou forem de sessões
     *     diferentes
     */
    public static RegistroDoEncerramento calcular(
            Sessao encerrada, EstadoDaSessao estado, NotaDeEngajamento nota, int respostasDaIa) {
        Objects.requireNonNull(encerrada, "encerrada");
        Objects.requireNonNull(estado, "estado");
        if (encerrada.status() != StatusDaSessao.ENCERRADA || estado.status() != StatusDaSessao.ENCERRADA) {
            throw new IllegalArgumentException("O registro do encerramento é calculado com a sessão já encerrada");
        }
        if (encerrada.id() == null || encerrada.id() != estado.sessaoId()) {
            throw new IllegalArgumentException(
                    "A sessão " + encerrada.id() + " e o estado da sessão " + estado.sessaoId() + " não combinam");
        }
        long total = segundos(Duration.between(encerrada.iniciadaEm(), encerrada.encerradaEm()));
        long emPausa = Math.min(total, segundos(estado.tempoEmPausaAte(encerrada.encerradaEm())));
        return new RegistroDoEncerramento(
                nota,
                estado.perguntasDaTurma(),
                respostasDaIa,
                Math.toIntExact(total - emPausa),
                Math.toIntExact(emPausa));
    }

    /**
     * RN-33: refaz, a partir do que o banco guarda, os contadores de uma sessão encerrada que ficou sem eles, como a
     * encerrada antes do RF-29. A retenção chama antes de apagar as mensagens, para as métricas sobreviverem à
     * exclusão das conversas (Stack, seção 6). O cálculo é o mesmo do encerramento, com o estado refeito dos eventos.
     *
     * <p>A nota não é refeita, porque só o professor a dá: o registro sai sem nota, e a sessão continua fora das
     * métricas (RN-28).
     *
     * @param historico o histórico da sessão encerrada, com todas as perguntas da turma
     * @param respostasDaIa as respostas do personagem gravadas na sessão
     * @throws IllegalArgumentException se a sessão não estiver encerrada
     */
    public static RegistroDoEncerramento refazer(HistoricoDaSessao historico, int respostasDaIa) {
        Objects.requireNonNull(historico, "historico");
        Sessao sessao = historico.sessao();
        if (sessao.status() != StatusDaSessao.ENCERRADA) {
            throw new IllegalArgumentException(
                    "Só a sessão encerrada tem os contadores refeitos, e a sessão " + sessao.id() + " está "
                            + sessao.status());
        }
        return calcular(sessao, EstadoDaSessao.reconstruir(historico), null, respostasDaIa);
    }

    /** Se o professor registrou a participação da turma (RN-28). */
    public boolean comNota() {
        return nota != null;
    }

    /** Segundos inteiros, truncados; zero se a duração for negativa. */
    private static long segundos(Duration duracao) {
        return duracao.isNegative() ? 0 : duracao.toSeconds();
    }
}
