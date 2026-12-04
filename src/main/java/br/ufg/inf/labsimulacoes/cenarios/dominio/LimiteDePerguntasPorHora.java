package br.ufg.inf.labsimulacoes.cenarios.dominio;

import br.ufg.inf.labsimulacoes.cenarios.CotaDePerguntasEsgotada;
import java.time.Duration;
import java.util.Objects;

/**
 * RN-38: quantas perguntas ao personagem cada usuário faz por janela de tempo, somando as do teste do
 * curador e as que ele digita nas sessões que conduz. Cada pergunta é uma chamada paga ao provedor
 * (RNF-13). Soma-se aos tetos de cada caminho, o {@link LimiteDoTeste} por versão e o limite da sessão
 * (RN-18): vale o que for atingido primeiro.
 *
 * @param perguntasPorJanela quantas perguntas cabem em uma janela
 * @param janela a janela, contada a partir da primeira pergunta dela
 */
public record LimiteDePerguntasPorHora(int perguntasPorJanela, Duration janela) {

    public LimiteDePerguntasPorHora {
        if (perguntasPorJanela < 1) {
            throw new IllegalArgumentException("O limite precisa aceitar ao menos uma pergunta: " + perguntasPorJanela);
        }
        Objects.requireNonNull(janela, "janela");
        if (janela.isNegative() || janela.isZero()) {
            throw new IllegalArgumentException("A janela do limite precisa ser positiva: " + janela);
        }
    }

    /**
     * @param contagem as perguntas do usuário na janela atual, contando esta
     * @throws CotaDePerguntasEsgotada se esta pergunta passar do limite, com o tempo que falta para a
     *     janela acabar
     */
    public void exigirDentro(ContagemNaJanela contagem) {
        if (contagem.perguntas() > perguntasPorJanela) {
            throw new CotaDePerguntasEsgotada(perguntasPorJanela, janela, contagem.restante());
        }
    }
}
