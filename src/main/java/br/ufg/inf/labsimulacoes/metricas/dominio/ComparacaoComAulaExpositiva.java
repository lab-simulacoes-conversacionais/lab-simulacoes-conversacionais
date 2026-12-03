package br.ufg.inf.labsimulacoes.metricas.dominio;

import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * RN-30: a comparação entre as sessões de simulação e as aulas expositivas de uma mesma série com o mesmo quiz. Um
 * grupo é a mesma versão do cenário, que define o quiz (o quiz da versão aprovada não muda, RN-08), e a mesma série
 * da turma. Ele só aparece com ao menos uma sessão de cada tipo.
 *
 * @param versaoId a versão do cenário aplicada nos dois lados
 * @param anoSerie a série, como cadastrada na primeira turma do grupo
 * @param simulacao os indicadores das sessões com o personagem
 * @param controle os indicadores das aulas expositivas
 */
public record ComparacaoComAulaExpositiva(
        long versaoId, String anoSerie, LadoDaComparacao simulacao, LadoDaComparacao controle) {

    private static final Comparator<ComparacaoComAulaExpositiva> ORDEM = Comparator
            .comparingLong(ComparacaoComAulaExpositiva::versaoId)
            .thenComparing(comparacao -> serie(comparacao.anoSerie()));

    /**
     * Um lado da comparação: o engajamento e o desempenho no quiz, somados sobre as sessões do lado.
     *
     * @param sessoes as sessões do lado, todas com nota e quiz
     */
    public record LadoDaComparacao(int sessoes, Engajamento engajamento, DesempenhoNoQuiz quiz) {

        public LadoDaComparacao {
            Objects.requireNonNull(engajamento, "engajamento");
            Objects.requireNonNull(quiz, "quiz");
            if (sessoes < 1) {
                throw new IllegalArgumentException("Cada lado da comparação tem ao menos uma sessão (RN-30)");
            }
        }
    }

    public ComparacaoComAulaExpositiva {
        Objects.requireNonNull(anoSerie, "anoSerie");
        Objects.requireNonNull(simulacao, "simulacao");
        Objects.requireNonNull(controle, "controle");
    }

    /**
     * Os grupos que já podem ser comparados, em ordem de versão e de série. Só entra a sessão que entra nas métricas
     * ({@link SessaoMedida#entraNasMetricas()}, RN-28) e que tem o quiz registrado, porque a comparação usa os dois. A sessão de
     * turma sem série conhecida fica de fora.
     *
     * <p>A série é comparada sem diferenciar maiúsculas nem espaços nas pontas e repetidos, porque é digitada no
     * cadastro da turma: "8º ano" e "8º Ano" são a mesma série.
     *
     * @param serieDaTurma a série de cada turma, pelo id
     */
    public static List<ComparacaoComAulaExpositiva> disponiveis(
            Collection<SessaoMedida> sessoes, Map<Long, String> serieDaTurma) {
        Map<Grupo, Lados> grupos = new LinkedHashMap<>();
        for (SessaoMedida sessao : sessoes) {
            String anoSerie = serieDaTurma.get(sessao.turmaId());
            if (!sessao.entraNasMetricas() || sessao.quiz() == null || anoSerie == null || anoSerie.isBlank()) {
                continue;
            }
            Lados lados = grupos.computeIfAbsent(
                    new Grupo(sessao.versaoId(), serie(anoSerie)), grupo -> new Lados(anoSerie.strip()));
            (sessao.tipo() == TipoDaSessao.SIMULACAO ? lados.simulacao : lados.controle).somar(sessao);
        }
        return grupos.entrySet().stream()
                .map(grupo -> grupo.getValue().comparacao(grupo.getKey().versaoId()))
                .filter(Objects::nonNull)
                .sorted(ORDEM)
                .toList();
    }

    private static String serie(String anoSerie) {
        return anoSerie.strip().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }

    private record Grupo(long versaoId, String serie) {}

    private static final class Lados {

        private final String anoSerie;
        private final CalculoDosIndicadores.Acumulador simulacao =
                new CalculoDosIndicadores.Acumulador(TipoDaSessao.SIMULACAO);
        private final CalculoDosIndicadores.Acumulador controle =
                new CalculoDosIndicadores.Acumulador(TipoDaSessao.CONTROLE);

        private Lados(String anoSerie) {
            this.anoSerie = anoSerie;
        }

        /** A comparação, ou {@code null} se faltar um dos lados. */
        private ComparacaoComAulaExpositiva comparacao(long versaoId) {
            int sessoesDeSimulacao = simulacao.engajamento().sessoes();
            int sessoesDeControle = controle.engajamento().sessoes();
            if (sessoesDeSimulacao == 0 || sessoesDeControle == 0) {
                return null;
            }
            return new ComparacaoComAulaExpositiva(
                    versaoId,
                    anoSerie,
                    new LadoDaComparacao(sessoesDeSimulacao, simulacao.engajamento(), simulacao.quiz()),
                    new LadoDaComparacao(sessoesDeControle, controle.engajamento(), controle.quiz()));
        }
    }
}
