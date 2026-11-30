package br.ufg.inf.labsimulacoes.cenarios.dominio;

import java.util.List;
import java.util.stream.Collectors;

/** O conteúdo da versão não atende às regras de conteúdo mínimo (RN-02, RN-03, RN-26). */
public class CenarioIncompleto extends RuntimeException {

    private final transient List<PendenciaDoCenario> pendencias;

    /** No envio à curadoria (RF-08). */
    public CenarioIncompleto(List<PendenciaDoCenario> pendencias) {
        this("O cenário não pode ir à curadoria", pendencias);
    }

    private CenarioIncompleto(String recusa, List<PendenciaDoCenario> pendencias) {
        super(recusa + ". Falta: "
                + pendencias.stream().map(PendenciaDoCenario::descricao).collect(Collectors.joining(", ")));
        this.pendencias = List.copyOf(pendencias);
    }

    /** Na aprovação, para a versão que foi à curadoria antes de uma regra nova (RN-26). */
    static CenarioIncompleto paraAprovar(List<PendenciaDoCenario> pendencias) {
        return new CenarioIncompleto("A versão não pode ser aprovada", pendencias);
    }

    public List<PendenciaDoCenario> pendencias() {
        return pendencias;
    }
}
