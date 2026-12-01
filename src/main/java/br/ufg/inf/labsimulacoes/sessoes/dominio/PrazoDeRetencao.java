package br.ufg.inf.labsimulacoes.sessoes.dominio;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Objects;

/**
 * RN-33: as conversas das sessões ficam guardadas até 90 dias após o fim da POC, para auditoria, e então são
 * excluídas. O fim da POC é o último dia dela, e os 90 dias contam a partir do dia seguinte: o último dia em que
 * as conversas ainda ficam guardadas é o fim da POC mais 90 dias. Os dias são os do fuso da escola.
 *
 * @param fimDaPoc o último dia da POC
 * @param fuso o fuso da escola, que decide em que dia cai cada instante
 */
public record PrazoDeRetencao(LocalDate fimDaPoc, ZoneId fuso) {

    /** RN-33: quantos dias as conversas ficam guardadas depois do fim da POC. */
    public static final int DIAS_DEPOIS_DA_POC = 90;

    public PrazoDeRetencao {
        Objects.requireNonNull(fimDaPoc, "fimDaPoc");
        Objects.requireNonNull(fuso, "fuso");
    }

    /** O último dia em que as conversas ainda ficam guardadas. */
    public LocalDate ultimoDiaGuardado() {
        return fimDaPoc.plusDays(DIAS_DEPOIS_DA_POC);
    }

    /** Se o prazo já venceu no instante dado: o dia dele, no fuso, já passou do último dia guardado. */
    public boolean vencidoEm(Instant agora) {
        Objects.requireNonNull(agora, "agora");
        return LocalDate.ofInstant(agora, fuso).isAfter(ultimoDiaGuardado());
    }
}
