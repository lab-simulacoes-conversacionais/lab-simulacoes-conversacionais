package br.ufg.inf.labsimulacoes.metricas.dominio;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Optional;

/**
 * Um indicador como fração: o numerador e o denominador ficam guardados, e o valor só é calculado na leitura.
 * Assim a agregação soma numeradores e denominadores, e nunca tira média de médias (RF-31).
 *
 * @param numerador o que se conta, como as sinalizações confirmadas
 * @param denominador sobre o que se conta, como as respostas da IA; zero quando não há base
 */
public record Razao(long numerador, long denominador) {

    /** Casas decimais do valor: 0,0125 é 1,25%. */
    public static final int ESCALA = 4;

    public Razao {
        if (numerador < 0 || denominador < 0) {
            throw new IllegalArgumentException(
                    "A razão não tem termos negativos: " + numerador + " / " + denominador);
        }
    }

    /**
     * O valor com {@value #ESCALA} casas, arredondado para o par mais próximo. Vazio sem denominador: sem base,
     * o indicador não existe, e não vale zero nem infinito.
     */
    public Optional<BigDecimal> valor() {
        if (denominador == 0) {
            return Optional.empty();
        }
        return Optional.of(BigDecimal.valueOf(numerador)
                .divide(BigDecimal.valueOf(denominador), ESCALA, RoundingMode.HALF_EVEN));
    }
}
