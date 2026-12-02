package br.ufg.inf.labsimulacoes.metricas.dominio;

/** Porta de persistência das versões aprovadas que as métricas recortam por cenário (RF-31). */
public interface VersoesMedidas {

    /**
     * Guarda a ligação da versão com o seu cenário, por upsert na chave da versão, sem contar nada: a reentrega do
     * mesmo evento deixa a linha igual.
     *
     * @return {@code true} se a linha mudou
     */
    boolean ligar(VersaoDoCenarioMedida versao);
}
