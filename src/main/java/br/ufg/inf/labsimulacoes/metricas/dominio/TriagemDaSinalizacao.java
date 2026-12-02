package br.ufg.inf.labsimulacoes.metricas.dominio;

import br.ufg.inf.labsimulacoes.metricas.dominio.SinalizacaoMedida.Gravidade;
import br.ufg.inf.labsimulacoes.metricas.dominio.SinalizacaoMedida.Situacao;
import java.time.Instant;
import java.util.Objects;

/**
 * O curador confirmou ou descartou uma sinalização (RF-24), como Métricas guarda: a decisão e a gravidade final, que
 * é a que vale na taxa de erros (RN-22, RN-29). Sem quem triou nem quem sinalizou (RN-31), sem textos (RNF-01).
 *
 * @param situacao {@code CONFIRMADA} ou {@code DESCARTADA}; uma triagem nunca é pendente
 * @param gravidadeFinal a gravidade dada na confirmação; nula na descartada
 */
public record TriagemDaSinalizacao(
        long sinalizacaoId, long versaoId, Situacao situacao, Gravidade gravidadeFinal, Instant triadaEm) {

    public TriagemDaSinalizacao {
        Objects.requireNonNull(situacao, "situacao");
        Objects.requireNonNull(triadaEm, "triadaEm");
        if (situacao == Situacao.PENDENTE) {
            throw new IllegalArgumentException("A triagem confirma ou descarta; nunca deixa a sinalização pendente");
        }
        if ((situacao == Situacao.CONFIRMADA) != (gravidadeFinal != null)) {
            throw new IllegalArgumentException("Só a sinalização confirmada tem gravidade final");
        }
    }
}
