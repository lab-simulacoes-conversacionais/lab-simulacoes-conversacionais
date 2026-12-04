package br.ufg.inf.labsimulacoes.cenarios;

import java.time.Duration;
import java.util.Objects;

/**
 * RN-38: o usuário já fez todas as perguntas ao personagem da janela, somando o teste do curador e as
 * sessões em sala. Fica no pacote raiz porque o módulo Sessões também a recebe, ao enviar a pergunta da
 * turma.
 */
public class CotaDePerguntasEsgotada extends RuntimeException {

    private final transient Duration espera;

    /**
     * @param perguntasPorJanela quantas perguntas cabem em uma janela
     * @param janela a duração da janela
     * @param espera quanto falta para a janela acabar e a contagem voltar a zero
     */
    public CotaDePerguntasEsgotada(int perguntasPorJanela, Duration janela, Duration espera) {
        super("Você já fez " + perguntasPorJanela + " perguntas ao personagem em " + janela.toMinutes()
                + " minutos, somando o teste dos cenários e as sessões em sala. Tente de novo em "
                + minutos(espera) + ".");
        this.espera = Objects.requireNonNull(espera, "espera");
    }

    /** Quanto falta para o usuário poder perguntar de novo. */
    public Duration espera() {
        return espera;
    }

    /** Arredonda para cima, para o aviso nunca prometer menos tempo que o real. */
    private static String minutos(Duration espera) {
        long minutos = (Math.max(espera.toSeconds(), 1) + 59) / 60;
        return minutos == 1 ? "1 minuto" : minutos + " minutos";
    }
}
