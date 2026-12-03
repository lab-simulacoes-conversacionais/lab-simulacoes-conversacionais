package br.ufg.inf.labsimulacoes.metricas.dominio;

import java.time.Instant;
import java.util.Objects;

/**
 * Uma resposta da IA foi sinalizada como possível erro (RF-23), como Métricas guarda: a sessão em que a resposta
 * saiu, para a sinalização entrar nos indicadores pela sessão (RN-29). Só ids e a data; sem quem sinalizou nem o
 * perfil dele (RN-31), sem textos (RNF-01).
 */
public record RegistroDaSinalizacao(long sinalizacaoId, long sessaoId, long versaoId, Instant registradaEm) {

    public RegistroDaSinalizacao {
        Objects.requireNonNull(registradaEm, "registradaEm");
    }
}
