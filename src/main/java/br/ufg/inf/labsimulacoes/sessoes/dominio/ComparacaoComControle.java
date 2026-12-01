package br.ufg.inf.labsimulacoes.sessoes.dominio;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * RN-30: a comparação entre as sessões de simulação e as sessões de controle, as aulas expositivas, de uma mesma
 * série com o mesmo quiz. Ela só existe quando há ao menos uma sessão de cada tipo.
 *
 * @param versaoId a versão do cenário, que define o quiz (RN-08)
 * @param anoSerie a série das turmas, como cadastrada na primeira turma do grupo
 * @param simulacoes as sessões de simulação, em ordem de id
 * @param controles as sessões de controle, em ordem de id
 */
public record ComparacaoComControle(long versaoId, String anoSerie, List<Long> simulacoes, List<Long> controles) {

    private static final Comparator<ComparacaoComControle> ORDEM = Comparator
            .comparingLong(ComparacaoComControle::versaoId)
            .thenComparing(comparacao -> serie(comparacao.anoSerie()));

    public ComparacaoComControle {
        Objects.requireNonNull(anoSerie, "anoSerie");
        simulacoes = simulacoes.stream().sorted().toList();
        controles = controles.stream().sorted().toList();
        if (simulacoes.isEmpty() || controles.isEmpty()) {
            throw new IllegalArgumentException("A comparação precisa de ao menos uma sessão de cada tipo (RN-30)");
        }
    }

    /**
     * RN-30: agrupa as sessões pela versão do cenário, que define o quiz, e pela série da turma, e devolve só os
     * grupos com ao menos uma sessão de simulação e uma de controle. A sessão que não entra na comparação
     * ({@link SessaoComparavel#entraNaComparacao()}) e a de turma que não existe mais ficam de fora.
     *
     * <p>A série é comparada sem diferenciar maiúsculas nem espaços nas pontas e repetidos, porque é digitada no
     * cadastro da turma: "8º ano" e "8º Ano" são a mesma série.
     *
     * @param serieDaTurma a série de cada turma, pelo id
     * @return em ordem de versão e de série
     */
    public static List<ComparacaoComControle> disponiveis(
            Collection<SessaoComparavel> sessoes, Map<Long, String> serieDaTurma) {
        Map<Grupo, Lados> grupos = new LinkedHashMap<>();
        for (SessaoComparavel sessao : sessoes) {
            String anoSerie = serieDaTurma.get(sessao.turmaId());
            if (!sessao.entraNaComparacao() || anoSerie == null || anoSerie.isBlank()) {
                continue;
            }
            Lados lados = grupos.computeIfAbsent(
                    new Grupo(sessao.versaoId(), serie(anoSerie)), grupo -> new Lados(anoSerie.strip()));
            (sessao.tipo() == TipoDaSessao.CONTROLE ? lados.controles : lados.simulacoes).add(sessao.sessaoId());
        }
        return grupos.entrySet().stream()
                .filter(grupo -> !grupo.getValue().simulacoes.isEmpty() && !grupo.getValue().controles.isEmpty())
                .map(grupo -> new ComparacaoComControle(grupo.getKey().versaoId(), grupo.getValue().anoSerie,
                        grupo.getValue().simulacoes, grupo.getValue().controles))
                .sorted(ORDEM)
                .toList();
    }

    private static String serie(String anoSerie) {
        return anoSerie.strip().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }

    private record Grupo(long versaoId, String serie) {}

    private static final class Lados {

        private final String anoSerie;
        private final List<Long> simulacoes = new ArrayList<>();
        private final List<Long> controles = new ArrayList<>();

        private Lados(String anoSerie) {
            this.anoSerie = anoSerie;
        }
    }
}
