package br.ufg.inf.labsimulacoes.metricas.dominio;

import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * O relatório agregado exportado (RF-32): o total do filtro, os grupos do recorte, se houver, e a comparação com a aula
 * expositiva, como a consulta dos indicadores os devolve para quem exporta. Quem não pode ver os números de um conjunto
 * na tela também não os vê no arquivo: o conjunto insuficiente vem sem nenhum número ({@link Medicao.Insuficiente}).
 *
 * <p>Nada identifica professores, e os grupos vêm na ordem de id da consulta, nunca pelo valor de um indicador
 * (RN-31).
 *
 * @param geradoEm o momento da exportação, no fuso da escola
 * @param grupos os grupos do recorte do pedido; vazio sem recorte
 */
public record Relatorio(
        PedidoDoRelatorio pedido,
        OffsetDateTime geradoEm,
        Medicao<Indicadores> total,
        List<GrupoMedido> grupos,
        List<ComparacaoMedida> comparacoes) {

    static final String SECAO_DO_RELATORIO = "Relatório";
    static final String SECAO_DO_TOTAL = "Total";
    static final String SECAO_DA_COMPARACAO = "Comparação com a aula expositiva";

    /** Sempre com os segundos, mesmo quando são zero, para outro programa ler com um padrão só. */
    private static final DateTimeFormatter MOMENTO = DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ssXXX");

    private static final Map<Recorte, String> NOME_DO_GRUPO =
            Map.of(Recorte.VERSAO, "Versão", Recorte.CENARIO, "Cenário", Recorte.TURMA, "Turma");
    private static final Map<TipoDaSessao, String> NOME_DO_TIPO =
            Map.of(TipoDaSessao.SIMULACAO, "Simulação", TipoDaSessao.CONTROLE, "Aula expositiva");

    public Relatorio {
        Objects.requireNonNull(pedido, "pedido");
        Objects.requireNonNull(geradoEm, "geradoEm");
        Objects.requireNonNull(total, "total");
        grupos = List.copyOf(grupos);
        comparacoes = List.copyOf(comparacoes);
        Optional<Recorte> recorte = pedido.recorteEscolhido();
        if (grupos.stream().anyMatch(grupo -> recorte.isEmpty() || grupo.recorte() != recorte.get())) {
            throw new IllegalArgumentException("Os grupos do relatório são todos do recorte pedido");
        }
    }

    /** O nome do arquivo, com o momento da exportação, como {@code relatorio-metricas-20261203-1430.csv}. */
    public String nomeDoArquivo() {
        return "relatorio-metricas-%1$tY%1$tm%1$td-%1$tH%1$tM.%2$s".formatted(geradoEm, pedido.formato().extensao());
    }

    /** As linhas do relatório: o cabeçalho com os filtros, o total, os grupos do recorte e a comparação. */
    public List<LinhaDoRelatorio> linhas() {
        List<LinhaDoRelatorio> linhas = new ArrayList<>();
        cabecalho(linhas);
        conjunto(linhas, SECAO_DO_TOTAL, "", total);
        pedido.recorteEscolhido().ifPresent(recorte -> {
            String secao = "Por " + NOME_DO_GRUPO.get(recorte).toLowerCase(Locale.ROOT);
            for (GrupoMedido grupo : grupos) {
                conjunto(linhas, secao, NOME_DO_GRUPO.get(recorte) + " " + grupo.id(), grupo.indicadores());
            }
        });
        for (ComparacaoMedida comparacao : comparacoes) {
            comparacao(linhas, comparacao);
        }
        return List.copyOf(linhas);
    }

    private void cabecalho(List<LinhaDoRelatorio> linhas) {
        FiltroDasMetricas filtro = pedido.filtro();
        linhas.add(new LinhaDoRelatorio(SECAO_DO_RELATORIO, "", "", "Gerado em",
                MOMENTO.format(geradoEm)));
        filtro(linhas, "Filtro: cenário", filtro.cenarioId());
        filtro(linhas, "Filtro: versão", filtro.versaoId());
        filtro(linhas, "Filtro: turma", filtro.turmaId());
        filtro(linhas, "Filtro: sessão", filtro.sessaoId());
        if (filtro.periodo() != null) {
            linhas.add(new LinhaDoRelatorio(SECAO_DO_RELATORIO, "", "", "Filtro: período",
                    filtro.periodo().inicio() + " a " + filtro.periodo().fim()));
        }
        linhas.add(new LinhaDoRelatorio(SECAO_DO_RELATORIO, "", "", "Recorte",
                pedido.recorteEscolhido().map(NOME_DO_GRUPO::get).orElse("Nenhum")));
    }

    /** O id vai como texto: é um identificador, não uma quantidade, e não ganha separador de milhar no PDF. */
    private static void filtro(List<LinhaDoRelatorio> linhas, String nome, Long id) {
        if (id != null) {
            linhas.add(new LinhaDoRelatorio(SECAO_DO_RELATORIO, "", "", nome, String.valueOf(id)));
        }
    }

    private static void conjunto(List<LinhaDoRelatorio> linhas, String secao, String grupo, Medicao<Indicadores> medicao) {
        if (medicao instanceof Medicao.Insuficiente<Indicadores> insuficiente) {
            linhas.add(insuficiente(secao, grupo, insuficiente));
            return;
        }
        Indicadores indicadores = medicao.disponivel();
        for (IndicadoresDoTipo doTipo : List.of(indicadores.simulacao(), indicadores.controle())) {
            var linhasDoTipo = new Linhas(linhas, secao, grupo, NOME_DO_TIPO.get(doTipo.tipo()));
            engajamento(linhasDoTipo, doTipo.engajamento());
            Uso uso = doTipo.uso();
            linhasDoTipo.add("Sessões com contadores", uso.sessoes());
            linhasDoTipo.add("Perguntas da turma por sessão", uso.perguntasPorSessao());
            linhasDoTipo.add("Respostas da IA por sessão", uso.respostasPorSessao());
            linhasDoTipo.add("Duração efetiva média (s)", uso.duracaoMediaSeg());
            linhasDoTipo.add("Tempo médio em pausa (s)", uso.tempoMedioEmPausaSeg());
            quiz(linhasDoTipo, doTipo.quiz());
            if (doTipo.tipo() == TipoDaSessao.SIMULACAO) {
                TaxaDeErros taxa = indicadores.taxaDeErros();
                linhasDoTipo.add("Sinalizações confirmadas, moderadas e graves", taxa.confirmadas());
                linhasDoTipo.add("Respostas da IA na taxa de erros", taxa.respostasDaIa());
                linhasDoTipo.add("Sinalizações pendentes de triagem", taxa.pendentes());
                linhasDoTipo.add("Taxa de erros factuais (fração)", taxa.taxa());
            }
        }
        ForaDasMetricas fora = indicadores.fora();
        var foraDasMetricas = new Linhas(linhas, secao, grupo, "");
        foraDasMetricas.add("Fora: sessões sem nota", fora.sessoesSemNota());
        foraDasMetricas.add("Fora: confirmadas das sessões sem nota", fora.confirmadasDasSessoesSemNota());
        foraDasMetricas.add("Fora: sessões sem contadores", fora.sessoesSemContadores());
        foraDasMetricas.add("Fora: confirmadas das sessões sem contadores", fora.confirmadasDasSessoesSemContadores());
        foraDasMetricas.add("Fora: confirmadas sem sessão", fora.sinalizacoesSemSessao());
        foraDasMetricas.add("Fora: confirmadas de sessões ainda não medidas", fora.confirmadasDeSessoesAindaNaoMedidas());
    }

    private static void comparacao(List<LinhaDoRelatorio> linhas, ComparacaoMedida medida) {
        String grupo = "Versão " + medida.versaoId() + " · " + medida.anoSerie();
        if (medida.comparacao() instanceof Medicao.Insuficiente<ComparacaoComAulaExpositiva> insuficiente) {
            linhas.add(insuficiente(SECAO_DA_COMPARACAO, grupo, insuficiente));
            return;
        }
        ComparacaoComAulaExpositiva comparacao = medida.comparacao().disponivel();
        for (var lado : List.of(
                Map.entry(TipoDaSessao.SIMULACAO, comparacao.simulacao()),
                Map.entry(TipoDaSessao.CONTROLE, comparacao.controle()))) {
            var linhasDoLado = new Linhas(linhas, SECAO_DA_COMPARACAO, grupo, NOME_DO_TIPO.get(lado.getKey()));
            linhasDoLado.add("Sessões", lado.getValue().sessoes());
            linhasDoLado.add("Engajamento médio (1 a 5)", lado.getValue().engajamento().media());
            linhasDoLado.add("Respostas do quiz", lado.getValue().quiz().respostas());
            linhasDoLado.add("Acertos do quiz", lado.getValue().quiz().acertos());
            linhasDoLado.add("Taxa de acerto do quiz (fração)", lado.getValue().quiz().taxaDeAcerto());
        }
    }

    private static void engajamento(Linhas linhas, Engajamento engajamento) {
        linhas.add("Sessões com nota", engajamento.sessoes());
        linhas.add("Engajamento médio (1 a 5)", engajamento.media());
        for (int nota = 1; nota <= 5; nota++) {
            linhas.add("Sessões com nota " + nota, engajamento.distribuicao().get(nota - 1));
        }
    }

    private static void quiz(Linhas linhas, DesempenhoNoQuiz quiz) {
        linhas.add("Sessões com quiz", quiz.sessoes());
        linhas.add("Presentes no quiz", quiz.presentes());
        linhas.add("Respostas do quiz", quiz.respostas());
        linhas.add("Acertos do quiz", quiz.acertos());
        linhas.add("Taxa de acerto do quiz (fração)", quiz.taxaDeAcerto());
    }

    /** Sem nenhum número do conjunto: só o mínimo configurado, como na tela. */
    private static LinhaDoRelatorio insuficiente(String secao, String grupo, Medicao.Insuficiente<?> insuficiente) {
        return new LinhaDoRelatorio(secao, grupo, "", "Situação",
                "Dados insuficientes: são necessárias ao menos " + insuficiente.minimoDeSessoes() + " sessões");
    }

    /** As linhas de um mesmo conjunto e tipo, que só mudam no indicador e no valor. */
    private record Linhas(List<LinhaDoRelatorio> linhas, String secao, String grupo, String tipo) {

        void add(String indicador, long valor) {
            linhas.add(new LinhaDoRelatorio(secao, grupo, tipo, indicador, valor));
        }

        /** A razão sem base fica sem valor, e não zero. */
        void add(String indicador, Razao razao) {
            linhas.add(new LinhaDoRelatorio(secao, grupo, tipo, indicador, razao.valor().orElse(null)));
        }
    }
}
