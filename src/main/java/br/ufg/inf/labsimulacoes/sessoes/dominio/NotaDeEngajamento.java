package br.ufg.inf.labsimulacoes.sessoes.dominio;

import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;

/**
 * RN-28: a participação da turma que o professor registra ao encerrar a sessão, de 1 a 5. Os requisitos dão
 * nome a três pontos da escala: 1 = quase ninguém, 3 = cerca de metade e 5 = praticamente todos; o 2 e o 4
 * ficam entre eles, sem nome próprio.
 *
 * <p>A nota é opcional: a sessão encerrada sem ela não entra nas métricas. A regra é aplicada pelo módulo Métricas,
 * em {@code SessaoMedida.entraNasMetricas()}, sobre a nota que chega pelo evento do encerramento.
 *
 * @param valor de {@link #MINIMA} a {@link #MAXIMA}
 */
public record NotaDeEngajamento(int valor) {

    public static final int MINIMA = 1;
    public static final int MAXIMA = 5;

    /** @throws NotaDeEngajamentoInvalida se o valor estiver fora de 1 a 5 */
    public NotaDeEngajamento {
        if (valor < MINIMA || valor > MAXIMA) {
            throw new NotaDeEngajamentoInvalida(valor);
        }
    }

    /** A escala inteira, de 1 a 5, na ordem: as opções que a tela do encerramento oferece. */
    public static List<NotaDeEngajamento> todas() {
        return IntStream.rangeClosed(MINIMA, MAXIMA).mapToObj(NotaDeEngajamento::new).toList();
    }

    /** O nome do ponto da escala no RN-28; vazio no 2 e no 4, que ficam entre os pontos nomeados. */
    public Optional<String> rotulo() {
        return switch (valor) {
            case 1 -> Optional.of("Quase ninguém");
            case 3 -> Optional.of("Cerca de metade");
            case 5 -> Optional.of("Praticamente todos");
            default -> Optional.empty();
        };
    }
}
