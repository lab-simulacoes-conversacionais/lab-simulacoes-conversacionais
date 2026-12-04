package br.ufg.inf.labsimulacoes.cenarios.dominio;

import java.time.Duration;
import java.util.Objects;

/**
 * Quantas perguntas ao personagem o usuário fez na janela atual, contando a última, e quanto falta para
 * a janela acabar (RN-38).
 *
 * @param perguntas as perguntas da janela, contando a que acabou de ser registrada
 * @param restante quanto falta para a contagem voltar a zero
 */
public record ContagemNaJanela(long perguntas, Duration restante) {

    public ContagemNaJanela {
        if (perguntas < 0) {
            throw new IllegalArgumentException("A contagem não pode ser negativa: " + perguntas);
        }
        Objects.requireNonNull(restante, "restante");
        if (restante.isNegative()) {
            throw new IllegalArgumentException("O tempo restante não pode ser negativo: " + restante);
        }
    }
}
