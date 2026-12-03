package br.ufg.inf.labsimulacoes.sessoes.dominio;

import java.util.Objects;
import java.util.Optional;

/**
 * RN-28: o que o professor decidiu sobre a participação da turma ao encerrar a sessão. Ou registra a nota, de 1 a
 * 5, ou encerra sem registrá-la de propósito; não há um terceiro caso, nem uma nota ausente por esquecimento. A
 * sessão encerrada sem a nota não entra nas métricas; a regra é aplicada pelo módulo Métricas, em
 * {@code SessaoMedida.entraNasMetricas()}.
 */
public final class ParticipacaoDaTurma {

    private static final ParticipacaoDaTurma NAO_REGISTRADA = new ParticipacaoDaTurma(null);

    private final NotaDeEngajamento nota;

    private ParticipacaoDaTurma(NotaDeEngajamento nota) {
        this.nota = nota;
    }

    /** O professor registrou a participação da turma. */
    public static ParticipacaoDaTurma registrada(NotaDeEngajamento nota) {
        return new ParticipacaoDaTurma(Objects.requireNonNull(nota, "nota"));
    }

    /** O professor escolheu encerrar sem registrar a participação da turma. */
    public static ParticipacaoDaTurma naoRegistrada() {
        return NAO_REGISTRADA;
    }

    /** A nota registrada; vazio quando o professor escolheu não registrá-la. */
    public Optional<NotaDeEngajamento> nota() {
        return Optional.ofNullable(nota);
    }

    @Override
    public boolean equals(Object outro) {
        return outro instanceof ParticipacaoDaTurma participacao && Objects.equals(nota, participacao.nota);
    }

    @Override
    public int hashCode() {
        return Objects.hashCode(nota);
    }

    @Override
    public String toString() {
        return nota == null ? "ParticipacaoDaTurma[não registrada]" : "ParticipacaoDaTurma[" + nota.valor() + "]";
    }
}
