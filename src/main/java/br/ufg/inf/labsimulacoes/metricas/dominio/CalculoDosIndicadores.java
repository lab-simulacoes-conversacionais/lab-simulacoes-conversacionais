package br.ufg.inf.labsimulacoes.metricas.dominio;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.function.ToLongFunction;

/**
 * RF-31: calcula os indicadores de um conjunto de sessões encerradas, já filtradas por quem chama (período, turma,
 * cenário). Cada indicador soma numeradores e denominadores sobre as sessões, e nunca tira média de médias.
 *
 * <p>Quem entra nas métricas é decidido só por {@link SessaoMedida#entraNasMetricas()} (RN-28). Dentro delas:
 *
 * <ul>
 *   <li>engajamento e quiz: todas as sessões com nota; o quiz, só as que o registraram;
 *   <li>uso e taxa de erros: só as que também têm os contadores do encerramento;
 *   <li>taxa de erros: só a simulação, porque a aula expositiva não tem respostas da IA.
 * </ul>
 *
 * <p>Uma sinalização entra pela sessão em que a resposta saiu. A de uma sessão que não está no conjunto, como a de
 * uma sessão fora do período, não entra em nada; a que perdeu a sessão só aparece em
 * {@link ForaDasMetricas#sinalizacoesSemSessao()}, e a de uma sessão que ainda não chegou às métricas, em
 * {@link ForaDasMetricas#confirmadasDeSessoesAindaNaoMedidas()}.
 */
public final class CalculoDosIndicadores {

    private CalculoDosIndicadores() {}

    /** Os indicadores do conjunto inteiro, como o total do período. */
    public static Indicadores calcular(Collection<SessaoMedida> sessoes, Collection<SinalizacaoMedida> sinalizacoes) {
        Map<Long, SessaoMedida> porId = porId(sessoes);
        var simulacao = new Acumulador(TipoDaSessao.SIMULACAO);
        var controle = new Acumulador(TipoDaSessao.CONTROLE);
        int sessoesSemNota = 0;
        int sessoesSemContadores = 0;
        long respostasDaIa = 0;
        for (SessaoMedida sessao : porId.values()) {
            if (!sessao.entraNasMetricas()) {
                sessoesSemNota++;
                continue;
            }
            (sessao.tipo() == TipoDaSessao.SIMULACAO ? simulacao : controle).somar(sessao);
            if (sessao.contadores() == null) {
                sessoesSemContadores++;
            } else if (sessao.tipo() == TipoDaSessao.SIMULACAO) {
                respostasDaIa += sessao.contadores().respostasDaIa();
            }
        }

        long confirmadas = 0;
        long pendentes = 0;
        long confirmadasDasSessoesSemNota = 0;
        long confirmadasDasSessoesSemContadores = 0;
        long sinalizacoesSemSessao = 0;
        long confirmadasDeSessoesAindaNaoMedidas = 0;
        for (SinalizacaoMedida sinalizacao : sinalizacoes) {
            boolean conta = sinalizacao.contaNaTaxaDeErros();
            if (sinalizacao.sessaoId() == null) {
                sinalizacoesSemSessao += conta ? 1 : 0;
                continue;
            }
            if (sinalizacao.sessaoAindaNaoMedida()) {
                confirmadasDeSessoesAindaNaoMedidas += conta ? 1 : 0;
                continue;
            }
            SessaoMedida sessao = porId.get(sinalizacao.sessaoId());
            if (sessao == null || sessao.tipo() != TipoDaSessao.SIMULACAO) {
                continue;
            }
            if (!sessao.entraNasMetricas()) {
                confirmadasDasSessoesSemNota += conta ? 1 : 0;
            } else if (sessao.contadores() == null) {
                confirmadasDasSessoesSemContadores += conta ? 1 : 0;
            } else if (conta) {
                confirmadas++;
            } else if (sinalizacao.pendente()) {
                pendentes++;
            }
        }

        return new Indicadores(
                simulacao.indicadores(),
                controle.indicadores(),
                new TaxaDeErros(confirmadas, respostasDaIa, pendentes),
                new ForaDasMetricas(
                        sessoesSemNota,
                        confirmadasDasSessoesSemNota,
                        sessoesSemContadores,
                        confirmadasDasSessoesSemContadores,
                        sinalizacoesSemSessao,
                        confirmadasDeSessoesAindaNaoMedidas));
    }

    /**
     * Os indicadores de cada grupo do recorte, em ordem de id. A sinalização vai para o grupo da sua sessão; a que
     * perdeu a sessão e a de uma sessão ainda não medida só têm grupo no recorte por versão, que elas conhecem.
     */
    public static List<IndicadoresDoGrupo> porRecorte(
            Recorte recorte, Collection<SessaoMedida> sessoes, Collection<SinalizacaoMedida> sinalizacoes) {
        Objects.requireNonNull(recorte, "recorte");
        ToLongFunction<SessaoMedida> chave = chave(recorte);
        Map<Long, SessaoMedida> porId = porId(sessoes);
        Map<Long, Grupo> grupos = new TreeMap<>();
        for (SessaoMedida sessao : porId.values()) {
            grupos.computeIfAbsent(chave.applyAsLong(sessao), id -> new Grupo()).sessoes.add(sessao);
        }
        for (SinalizacaoMedida sinalizacao : sinalizacoes) {
            if (sinalizacao.sessaoId() == null || sinalizacao.sessaoAindaNaoMedida()) {
                if (recorte == Recorte.VERSAO) {
                    grupos.computeIfAbsent(sinalizacao.versaoId(), id -> new Grupo()).sinalizacoes.add(sinalizacao);
                }
                continue;
            }
            SessaoMedida sessao = porId.get(sinalizacao.sessaoId());
            if (sessao != null) {
                grupos.get(chave.applyAsLong(sessao)).sinalizacoes.add(sinalizacao);
            }
        }
        return grupos.entrySet().stream()
                .map(grupo -> new IndicadoresDoGrupo(
                        recorte, grupo.getKey(), calcular(grupo.getValue().sessoes, grupo.getValue().sinalizacoes)))
                .toList();
    }

    private static ToLongFunction<SessaoMedida> chave(Recorte recorte) {
        return switch (recorte) {
            case SESSAO -> SessaoMedida::sessaoId;
            case VERSAO -> SessaoMedida::versaoId;
            case CENARIO -> SessaoMedida::cenarioId;
            case TURMA -> SessaoMedida::turmaId;
        };
    }

    private static Map<Long, SessaoMedida> porId(Collection<SessaoMedida> sessoes) {
        Map<Long, SessaoMedida> porId = new TreeMap<>();
        for (SessaoMedida sessao : sessoes) {
            if (porId.putIfAbsent(sessao.sessaoId(), sessao) != null) {
                throw new IllegalArgumentException("A sessão " + sessao.sessaoId() + " veio duas vezes");
            }
        }
        return porId;
    }

    private static final class Grupo {

        private final List<SessaoMedida> sessoes = new ArrayList<>();
        private final List<SinalizacaoMedida> sinalizacoes = new ArrayList<>();
    }

    /** Soma as sessões de um tipo que entram nas métricas; a comparação (RN-30) soma cada lado com ele. */
    static final class Acumulador {

        private final TipoDaSessao tipo;
        private final int[] notas = new int[5];
        private int sessoesComNota;
        private int sessoesComContadores;
        private long perguntas;
        private long respostas;
        private long duracao;
        private long pausa;
        private int sessoesComQuiz;
        private long presentes;
        private long respostasDoQuiz;
        private long acertos;

        Acumulador(TipoDaSessao tipo) {
            this.tipo = tipo;
        }

        /** Só para a sessão que entra nas métricas, com a nota. */
        void somar(SessaoMedida sessao) {
            notas[sessao.engajamento() - 1]++;
            sessoesComNota++;
            if (sessao.contadores() != null) {
                ContadoresDaSessao contadores = sessao.contadores();
                sessoesComContadores++;
                perguntas += contadores.perguntasDaTurma();
                respostas += contadores.respostasDaIa();
                duracao += contadores.duracaoEfetivaSeg();
                pausa += contadores.tempoEmPausaSeg();
            }
            if (sessao.quiz() != null) {
                QuizDaSessao quiz = sessao.quiz();
                sessoesComQuiz++;
                presentes += quiz.presentes();
                respostasDoQuiz += quiz.respostas();
                acertos += quiz.acertos();
            }
        }

        Engajamento engajamento() {
            return new Engajamento(sessoesComNota, List.of(notas[0], notas[1], notas[2], notas[3], notas[4]));
        }

        DesempenhoNoQuiz quiz() {
            return new DesempenhoNoQuiz(sessoesComQuiz, presentes, respostasDoQuiz, acertos);
        }

        IndicadoresDoTipo indicadores() {
            return new IndicadoresDoTipo(
                    tipo,
                    engajamento(),
                    new Uso(sessoesComContadores, perguntas, respostas, duracao, pausa),
                    quiz());
        }
    }
}
