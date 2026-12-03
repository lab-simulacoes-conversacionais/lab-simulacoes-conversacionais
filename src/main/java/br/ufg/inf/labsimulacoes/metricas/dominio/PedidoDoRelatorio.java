package br.ufg.inf.labsimulacoes.metricas.dominio;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * O que se pede ao exportar um relatório (RF-32): o formato, os filtros do painel e, se houver, um recorte.
 *
 * <p>O relatório é agregado: não aceita o recorte por sessão, que no painel traz uma linha por aula (RN-31). O filtro
 * por sessão continua valendo para o curador, como no painel, porque traz os indicadores somados daquela sessão.
 *
 * @param recorte como os grupos do relatório são formados, ou {@code null} para só o total e a comparação
 */
public record PedidoDoRelatorio(FormatoDoRelatorio formato, FiltroDasMetricas filtro, Recorte recorte) {

    /** @throws RecorteForaDoRelatorio se o recorte for por sessão */
    public PedidoDoRelatorio {
        Objects.requireNonNull(formato, "formato");
        Objects.requireNonNull(filtro, "filtro");
        if (recorte == Recorte.SESSAO) {
            throw new RecorteForaDoRelatorio();
        }
    }

    public Optional<Recorte> recorteEscolhido() {
        return Optional.ofNullable(recorte);
    }

    /**
     * Os filtros e o recorte que vieram, para o registro da exportação no log (RN-35): só ids, datas e o nome do
     * recorte, nunca um texto digitado. Vazio sem nenhum. Sempre na mesma ordem: cenário, versão, turma, sessão,
     * período e recorte.
     */
    public Map<String, String> filtrosParaOLog() {
        Map<String, String> filtros = new LinkedHashMap<>();
        colocar(filtros, "cenarioId", filtro.cenarioId());
        colocar(filtros, "versaoId", filtro.versaoId());
        colocar(filtros, "turmaId", filtro.turmaId());
        colocar(filtros, "sessaoId", filtro.sessaoId());
        if (filtro.periodo() != null) {
            filtros.put("inicio", filtro.periodo().inicio().toString());
            filtros.put("fim", filtro.periodo().fim().toString());
        }
        if (recorte != null) {
            filtros.put("recorte", recorte.name());
        }
        return Collections.unmodifiableMap(filtros);
    }

    private static void colocar(Map<String, String> filtros, String nome, Long id) {
        if (id != null) {
            filtros.put(nome, String.valueOf(id));
        }
    }
}
