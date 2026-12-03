package br.ufg.inf.labsimulacoes.metricas.dominio;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Objects;

/**
 * O período das métricas (RF-31): do primeiro ao último dia, os dois incluídos, no fuso da escola. A sessão entra
 * pelo dia do encerramento, e as suas sinalizações vão com ela, mesmo que tenham sido triadas depois: assim o
 * numerador e o denominador da taxa de erros têm a mesma base.
 */
public record Periodo(LocalDate inicio, LocalDate fim) {

    public Periodo {
        Objects.requireNonNull(inicio, "inicio");
        Objects.requireNonNull(fim, "fim");
        if (fim.isBefore(inicio)) {
            throw new IllegalArgumentException("O período termina antes de começar: " + inicio + " a " + fim);
        }
    }

    /** A meia-noite do primeiro dia, incluída. */
    public Instant inicioEm(ZoneId fuso) {
        return inicio.atStartOfDay(fuso).toInstant();
    }

    /** A meia-noite do dia seguinte ao último, excluída. */
    public Instant fimExclusivoEm(ZoneId fuso) {
        return fim.plusDays(1).atStartOfDay(fuso).toInstant();
    }

    public boolean contem(Instant instante, ZoneId fuso) {
        Objects.requireNonNull(instante, "instante");
        return !instante.isBefore(inicioEm(fuso)) && instante.isBefore(fimExclusivoEm(fuso));
    }
}
