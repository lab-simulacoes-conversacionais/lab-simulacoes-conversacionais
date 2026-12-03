package br.ufg.inf.labsimulacoes.metricas.dominio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Test;

/** RF-32: o conteúdo do relatório exportado, igual no CSV e no PDF, sem nada que identifique professores (RN-31). */
class RelatorioTest {

    private static final OffsetDateTime GERADO_EM = OffsetDateTime.of(2026, 12, 3, 14, 30, 15, 999, ZoneOffset.ofHours(-3));

    private static final Indicadores INDICADORES = new Indicadores(
            new IndicadoresDoTipo(
                    TipoDaSessao.SIMULACAO,
                    new Engajamento(2, List.of(0, 1, 0, 1, 0)),
                    new Uso(2, 16, 12, 2700, 300),
                    new DesempenhoNoQuiz(1, 20, 40, 30)),
            new IndicadoresDoTipo(
                    TipoDaSessao.CONTROLE, new Engajamento(1, List.of(0, 0, 1, 0, 0)), Uso.vazio(), DesempenhoNoQuiz.vazio()),
            new TaxaDeErros(2, 12, 1),
            new ForaDasMetricas(1, 1, 0, 0, 1, 0));

    private static final Medicao<Indicadores> DISPONIVEL = new Medicao.Disponivel<>(INDICADORES);

    @Test
    void cabecalhoTrazOMomentoOsFiltrosEORecorte() {
        var periodo = new Periodo(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30));
        var filtro = new FiltroDasMetricas(1350L, 20L, 30L, 40L, periodo);

        assertThat(relatorio(filtro, Recorte.TURMA, DISPONIVEL, List.of(), List.of()).linhas())
                .filteredOn(linha -> linha.secao().equals("Relatório"))
                .extracting(LinhaDoRelatorio::indicador, LinhaDoRelatorio::valor)
                .containsExactly(
                        tuple("Gerado em", "2026-12-03T14:30:15-03:00"),
                        tuple("Filtro: cenário", "1350"),
                        tuple("Filtro: versão", "20"),
                        tuple("Filtro: turma", "30"),
                        tuple("Filtro: sessão", "40"),
                        tuple("Filtro: período", "2026-11-01 a 2026-11-30"),
                        tuple("Recorte", "Turma"));
    }

    /** OffsetDateTime.toString() omitiria os segundos zerados; o relatório mantém sempre o mesmo padrão. */
    @Test
    void momentoTemSegundosMesmoQuandoSaoZero() {
        var naHoraCheia = new Relatorio(
                new PedidoDoRelatorio(FormatoDoRelatorio.CSV, FiltroDasMetricas.nenhum(), null),
                OffsetDateTime.of(2026, 12, 3, 14, 30, 0, 0, ZoneOffset.ofHours(-3)),
                DISPONIVEL,
                List.of(),
                List.of());

        assertThat(naHoraCheia.linhas().getFirst().valor()).isEqualTo("2026-12-03T14:30:00-03:00");
    }

    @Test
    void semFiltroNemRecorteOCabecalhoDizNenhum() {
        assertThat(relatorio(FiltroDasMetricas.nenhum(), null, DISPONIVEL, List.of(), List.of()).linhas())
                .filteredOn(linha -> linha.secao().equals("Relatório"))
                .extracting(LinhaDoRelatorio::indicador)
                .containsExactly("Gerado em", "Recorte");
    }

    /** Os números de cada tipo separados, a taxa de erros só na simulação e o que ficou fora à parte. */
    @Test
    void totalTrazOsIndicadoresDeCadaTipo() {
        List<LinhaDoRelatorio> total = relatorio(FiltroDasMetricas.nenhum(), null, DISPONIVEL, List.of(), List.of())
                .linhas().stream().filter(linha -> linha.secao().equals("Total")).toList();

        assertThat(total).contains(
                new LinhaDoRelatorio("Total", "", "Simulação", "Sessões com nota", 2L),
                new LinhaDoRelatorio("Total", "", "Simulação", "Engajamento médio (1 a 5)", new BigDecimal("3.0000")),
                new LinhaDoRelatorio("Total", "", "Simulação", "Sessões com nota 2", 1L),
                new LinhaDoRelatorio("Total", "", "Simulação", "Perguntas da turma por sessão", new BigDecimal("8.0000")),
                new LinhaDoRelatorio("Total", "", "Simulação", "Duração efetiva média (s)", new BigDecimal("1350.0000")),
                new LinhaDoRelatorio("Total", "", "Simulação", "Taxa de acerto do quiz (fração)", new BigDecimal("0.7500")),
                new LinhaDoRelatorio("Total", "", "Simulação", "Sinalizações confirmadas, moderadas e graves", 2L),
                new LinhaDoRelatorio("Total", "", "Simulação", "Taxa de erros factuais (fração)", new BigDecimal("0.1667")),
                new LinhaDoRelatorio("Total", "", "Aula expositiva", "Engajamento médio (1 a 5)", new BigDecimal("3.0000")),
                new LinhaDoRelatorio("Total", "", "", "Fora: sessões sem nota", 1L),
                new LinhaDoRelatorio("Total", "", "", "Fora: confirmadas sem sessão", 1L));
        assertThat(total)
                .filteredOn(linha -> linha.tipo().equals("Aula expositiva"))
                .extracting(LinhaDoRelatorio::indicador)
                .doesNotContain("Taxa de erros factuais (fração)");
    }

    /** Sem base, a média não existe: fica sem valor, e não zero. */
    @Test
    void indicadorSemBaseFicaSemValor() {
        assertThat(relatorio(FiltroDasMetricas.nenhum(), null, DISPONIVEL, List.of(), List.of()).linhas())
                .contains(new LinhaDoRelatorio("Total", "", "Aula expositiva", "Perguntas da turma por sessão", null));
    }

    /** O arquivo não mostra o que a tela esconde: o conjunto insuficiente não traz nenhum número. */
    @Test
    void conjuntoInsuficienteNaoTrazNumeros() {
        var grupos = List.of(new GrupoMedido(Recorte.VERSAO, 7, new Medicao.Insuficiente<>(3)));

        List<LinhaDoRelatorio> linhas =
                relatorio(FiltroDasMetricas.nenhum(), Recorte.VERSAO, new Medicao.Insuficiente<>(3), grupos, List.of())
                        .linhas();

        assertThat(linhas).filteredOn(linha -> !linha.secao().equals("Relatório")).containsExactly(
                new LinhaDoRelatorio("Total", "", "", "Situação",
                        "Dados insuficientes: são necessárias ao menos 3 sessões"),
                new LinhaDoRelatorio("Por versão", "Versão 7", "", "Situação",
                        "Dados insuficientes: são necessárias ao menos 3 sessões"));
    }

    @Test
    void gruposDoRecorteVemNaOrdemDaConsulta() {
        var grupos = List.of(new GrupoMedido(Recorte.TURMA, 3, DISPONIVEL), new GrupoMedido(Recorte.TURMA, 9, DISPONIVEL));

        assertThat(relatorio(FiltroDasMetricas.nenhum(), Recorte.TURMA, DISPONIVEL, grupos, List.of()).linhas())
                .filteredOn(linha -> linha.secao().equals("Por turma"))
                .extracting(LinhaDoRelatorio::grupo)
                .containsSubsequence("Turma 3", "Turma 9")
                .containsOnly("Turma 3", "Turma 9");
    }

    @Test
    void comparacaoTrazCadaLadoOuOAvisoDeInsuficiente() {
        var lado = new ComparacaoComAulaExpositiva.LadoDaComparacao(
                2, new Engajamento(2, List.of(0, 0, 0, 2, 0)), new DesempenhoNoQuiz(2, 40, 80, 60));
        var controle = new ComparacaoComAulaExpositiva.LadoDaComparacao(
                1, new Engajamento(1, List.of(0, 0, 1, 0, 0)), new DesempenhoNoQuiz(1, 25, 50, 20));
        var comparacoes = List.of(
                new ComparacaoMedida(5, "8º ano",
                        new Medicao.Disponivel<>(new ComparacaoComAulaExpositiva(5, "8º ano", lado, controle))),
                new ComparacaoMedida(6, "9º ano", new Medicao.Insuficiente<>(3)));

        List<LinhaDoRelatorio> linhas =
                relatorio(FiltroDasMetricas.nenhum(), null, DISPONIVEL, List.of(), comparacoes).linhas().stream()
                        .filter(linha -> linha.secao().equals("Comparação com a aula expositiva"))
                        .toList();

        assertThat(linhas).contains(
                new LinhaDoRelatorio("Comparação com a aula expositiva", "Versão 5 · 8º ano", "Simulação", "Sessões", 2L),
                new LinhaDoRelatorio("Comparação com a aula expositiva", "Versão 5 · 8º ano", "Simulação",
                        "Engajamento médio (1 a 5)", new BigDecimal("4.0000")),
                new LinhaDoRelatorio("Comparação com a aula expositiva", "Versão 5 · 8º ano", "Aula expositiva",
                        "Taxa de acerto do quiz (fração)", new BigDecimal("0.4000")),
                new LinhaDoRelatorio("Comparação com a aula expositiva", "Versão 6 · 9º ano", "", "Situação",
                        "Dados insuficientes: são necessárias ao menos 3 sessões"));
        assertThat(linhas).filteredOn(linha -> linha.grupo().contains("9º ano")).hasSize(1);
    }

    /** RN-31: nenhuma linha fala de professor, nem há como: os tipos da consulta não o trazem. */
    @Test
    void nadaIdentificaProfessores() {
        assertThat(relatorio(FiltroDasMetricas.nenhum(), null, DISPONIVEL, List.of(), List.of()).linhas())
                .allSatisfy(linha -> assertThat(String.join(" ", linha.secao(), linha.grupo(), linha.tipo(),
                                linha.indicador(), String.valueOf(linha.valor())))
                        .doesNotContainIgnoringCase("professor"));
    }

    @Test
    void nomeDoArquivoTemOMomentoEAExtensao() {
        assertThat(relatorio(FiltroDasMetricas.nenhum(), null, DISPONIVEL, List.of(), List.of()).nomeDoArquivo())
                .isEqualTo("relatorio-metricas-20261203-1430.csv");
    }

    @Test
    void gruposSaoDoRecortePedido() {
        var deVersao = List.of(new GrupoMedido(Recorte.VERSAO, 1, DISPONIVEL));

        assertThatThrownBy(() -> relatorio(FiltroDasMetricas.nenhum(), Recorte.TURMA, DISPONIVEL, deVersao, List.of()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> relatorio(FiltroDasMetricas.nenhum(), null, DISPONIVEL, deVersao, List.of()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void linhaSoAceitaNumerosETextos() {
        assertThatThrownBy(() -> new LinhaDoRelatorio("Total", "", "", "Indicador", 1.5))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new LinhaDoRelatorio(null, "", "", "Indicador", 1L))
                .isInstanceOf(NullPointerException.class);
    }

    private static Relatorio relatorio(
            FiltroDasMetricas filtro,
            Recorte recorte,
            Medicao<Indicadores> total,
            List<GrupoMedido> grupos,
            List<ComparacaoMedida> comparacoes) {
        return new Relatorio(
                new PedidoDoRelatorio(FormatoDoRelatorio.CSV, filtro, recorte), GERADO_EM, total, grupos, comparacoes);
    }
}
