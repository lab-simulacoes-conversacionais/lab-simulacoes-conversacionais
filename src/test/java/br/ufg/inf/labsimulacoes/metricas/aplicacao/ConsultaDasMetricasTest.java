package br.ufg.inf.labsimulacoes.metricas.aplicacao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import br.ufg.inf.labsimulacoes.InfraestruturaDeTeste;
import br.ufg.inf.labsimulacoes.metricas.dominio.ComparacaoComAulaExpositiva;
import br.ufg.inf.labsimulacoes.metricas.dominio.DesempenhoNoQuiz;
import br.ufg.inf.labsimulacoes.metricas.dominio.Engajamento;
import br.ufg.inf.labsimulacoes.metricas.dominio.FiltroDasMetricas;
import br.ufg.inf.labsimulacoes.metricas.dominio.ForaDasMetricas;
import br.ufg.inf.labsimulacoes.metricas.dominio.GrupoMedido;
import br.ufg.inf.labsimulacoes.metricas.dominio.Indicadores;
import br.ufg.inf.labsimulacoes.metricas.dominio.Medicao;
import br.ufg.inf.labsimulacoes.metricas.dominio.Periodo;
import br.ufg.inf.labsimulacoes.metricas.dominio.Recorte;
import br.ufg.inf.labsimulacoes.metricas.dominio.TaxaDeErros;
import br.ufg.inf.labsimulacoes.metricas.dominio.Uso;
import br.ufg.inf.labsimulacoes.sessoes.DadosDeSessao;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.annotation.Transactional;

/**
 * RF-31: a consulta dos indicadores sobre as tabelas de Métricas, os recortes, os filtros e quem vê o quê. Os dados
 * entram direto em metrica_*, como os ouvintes os deixariam, com versões, cenários e turmas só deste teste e sessões
 * encerradas em junho de 2001, para não se misturar com o que os outros testes deixam no banco. Cada teste desfaz o
 * que gravou.
 */
@SpringBootTest
@Import(InfraestruturaDeTeste.class)
@Transactional
class ConsultaDasMetricasTest {

    private static final Periodo JUNHO = new Periodo(LocalDate.of(2001, 6, 1), LocalDate.of(2001, 6, 30));
    private static final Periodo AGOSTO = new Periodo(LocalDate.of(2001, 8, 1), LocalDate.of(2001, 8, 31));

    @Autowired
    private ConsultaDasMetricas consulta;

    @Autowired
    private JdbcTemplate jdbc;

    private long base;
    private long versao1;
    private long versao2;
    private long versao3;
    private long cenario1;
    private long cenario2;
    private long turma1;
    private long turma2;
    /** S1 e S2 simulação, S3 controle, S4 sem nota, S5 de uma versão sem respostas da IA. */
    private long s1;
    private long s2;
    private long s3;
    private long s4;
    private long s5;

    @BeforeEach
    void gravarAsMetricas() {
        var dados = new DadosDeSessao(jdbc);
        base = 9_000_000_000L + System.nanoTime() % 1_000_000_000L;
        versao1 = base + 1;
        versao2 = base + 2;
        versao3 = base + 3;
        cenario1 = base + 11;
        cenario2 = base + 12;
        // As turmas existem de verdade, para a comparação achar a série pelo Acesso: as duas são "8º ano".
        turma1 = dados.turma();
        turma2 = dados.turma();
        versao(versao1, cenario1);
        versao(versao2, cenario1);
        versao(versao3, cenario2);

        s1 = sessao(21, versao1, turma1, "SIMULACAO", 4, "10, 8, 1500, 300", "2001-06-10T15:00:00Z");
        s2 = sessao(22, versao1, turma2, "SIMULACAO", 2, "6, 4, 1200, 0", "2001-06-11T15:00:00Z");
        s3 = sessao(23, versao1, turma1, "CONTROLE", 3, "0, 0, 2700, 0", "2001-06-12T15:00:00Z");
        s4 = sessao(24, versao2, turma1, "SIMULACAO", null, "5, 5, 900, 0", "2001-06-13T15:00:00Z");
        s5 = sessao(25, versao3, turma2, "SIMULACAO", 5, "0, 0, 600, 0", "2001-06-14T15:00:00Z");
        quiz(s1, 20, 2, 40, 30);
        quiz(s3, 25, 2, 50, 20);

        sinalizacao(31, s1, versao1, "CONFIRMADA", "GRAVE");
        sinalizacao(32, s1, versao1, "CONFIRMADA", "LEVE");
        sinalizacao(33, s1, versao1, "PENDENTE", null);
        sinalizacao(34, s2, versao1, "CONFIRMADA", "MODERADA");
        sinalizacao(35, s4, versao2, "CONFIRMADA", "GRAVE");
        sinalizacao(36, null, versao1, "CONFIRMADA", "GRAVE");
        entrar("ROLE_CURADOR");
    }

    @AfterEach
    void sair() {
        SecurityContextHolder.clearContext();
    }

    // ---------------------------------------------------------------------------------------------
    // Total do período
    // ---------------------------------------------------------------------------------------------

    /**
     * Os indicadores do período: a simulação e o controle separados, a taxa de erros só da simulação e, à parte, o
     * que ficou de fora.
     */
    @Test
    void totalDoPeriodo() {
        Indicadores junho = totalDisponivel(FiltroDasMetricas.doPeriodo(JUNHO));

        assertThat(junho.simulacao().engajamento()).isEqualTo(new Engajamento(3, List.of(0, 1, 0, 1, 1)));
        assertThat(junho.simulacao().engajamento().media().valor()).contains(new BigDecimal("3.6667"));
        assertThat(junho.simulacao().uso()).isEqualTo(new Uso(3, 16, 12, 3300, 300));
        assertThat(junho.simulacao().quiz()).isEqualTo(new DesempenhoNoQuiz(1, 20, 40, 30));
        assertThat(junho.controle().engajamento()).isEqualTo(new Engajamento(1, List.of(0, 0, 1, 0, 0)));
        assertThat(junho.controle().quiz().taxaDeAcerto().valor()).contains(new BigDecimal("0.4000"));
        assertThat(junho.taxaDeErros()).isEqualTo(new TaxaDeErros(2, 12, 1));
        assertThat(junho.taxaDeErros().taxa().valor()).contains(new BigDecimal("0.1667"));
        // (c) A sessão sem nota só aparece aqui, com a sinalização grave dela; a sem sessão fica fora do período.
        assertThat(junho.fora()).isEqualTo(new ForaDasMetricas(1, 1, 0, 0, 0, 0));
    }

    /** (e) Período vazio: nenhuma razão tem valor, e nenhuma vale zero. */
    @Test
    void periodoVazioNaoTemBase() {
        Indicadores vazio = totalDisponivel(FiltroDasMetricas.doPeriodo(
                new Periodo(LocalDate.of(1990, 1, 1), LocalDate.of(1990, 1, 31))));

        assertThat(vazio.taxaDeErros()).isEqualTo(TaxaDeErros.vazia());
        assertThat(vazio.taxaDeErros().taxa().valor()).isEmpty();
        assertThat(vazio.simulacao().engajamento().media().valor()).isEmpty();
        assertThat(vazio.simulacao().quiz().taxaDeAcerto().valor()).isEmpty();
        assertThat(vazio.simulacao().uso().duracaoMediaSeg().valor()).isEmpty();
        assertThat(vazio.fora()).isEqualTo(ForaDasMetricas.nada());
    }

    /** (b) O período inclui o primeiro e o último dia inteiros, no fuso da escola (America/Sao_Paulo). */
    @Test
    void periodoIncluiOsDoisDiasInteirosNoFusoDaEscola() {
        long noPrimeiroInstante = sessao(41, versao3, turma1, "SIMULACAO", 1, "1, 1, 60, 0", "2001-07-01T03:00:00Z");
        long noUltimoInstante = sessao(42, versao3, turma1, "SIMULACAO", 1, "1, 1, 60, 0", "2001-07-31T02:59:59Z");
        sessao(43, versao3, turma1, "SIMULACAO", 1, "1, 1, 60, 0", "2001-07-01T02:59:59Z");
        sessao(44, versao3, turma1, "SIMULACAO", 1, "1, 1, 60, 0", "2001-07-31T03:00:00Z");
        Periodo julho = new Periodo(LocalDate.of(2001, 7, 1), LocalDate.of(2001, 7, 30));

        assertThat(consulta.porRecorte(Recorte.SESSAO, FiltroDasMetricas.doPeriodo(julho)))
                .extracting(GrupoMedido::id)
                .containsExactly(noPrimeiroInstante, noUltimoInstante);
    }

    // ---------------------------------------------------------------------------------------------
    // (b) Recortes e filtros
    // ---------------------------------------------------------------------------------------------

    /** (e) Por versão, em ordem de id; a versão sem respostas da IA não tem taxa, e a só com sem nota fica de fora. */
    @Test
    void recortePorVersao() {
        List<GrupoMedido> grupos = consulta.porRecorte(Recorte.VERSAO, FiltroDasMetricas.doPeriodo(JUNHO));

        assertThat(grupos).extracting(GrupoMedido::id).containsExactly(versao1, versao2, versao3);
        assertThat(grupos.get(0).indicadores().disponivel().taxaDeErros()).isEqualTo(new TaxaDeErros(2, 12, 1));
        assertThat(grupos.get(1).indicadores().disponivel().simulacao().uso()).isEqualTo(Uso.vazio());
        assertThat(grupos.get(1).indicadores().disponivel().fora().sessoesSemNota()).isEqualTo(1);
        assertThat(grupos.get(2).indicadores().disponivel().taxaDeErros()).isEqualTo(new TaxaDeErros(0, 0, 0));
        assertThat(grupos.get(2).indicadores().disponivel().taxaDeErros().taxa().valor()).as("sem base, e não zero").isEmpty();
    }

    @Test
    void recortePorCenarioETurma() {
        assertThat(consulta.porRecorte(Recorte.CENARIO, FiltroDasMetricas.doPeriodo(JUNHO)))
                .extracting(GrupoMedido::id)
                .containsExactly(cenario1, cenario2);
        List<GrupoMedido> porTurma = consulta.porRecorte(Recorte.TURMA, FiltroDasMetricas.doPeriodo(JUNHO));
        assertThat(porTurma).extracting(GrupoMedido::id).containsExactly(turma1, turma2);
        assertThat(porTurma.get(1).indicadores().disponivel().simulacao().uso().sessoes()).isEqualTo(2);
    }

    @Test
    void recortePorSessaoDoCurador() {
        assertThat(consulta.porRecorte(Recorte.SESSAO, FiltroDasMetricas.doPeriodo(JUNHO)))
                .extracting(GrupoMedido::id)
                .containsExactly(s1, s2, s3, s4, s5);
    }

    /** Os filtros se combinam; sem período nem turma, a sinalização que perdeu a sessão entra pela versão. */
    @Test
    void filtrosSeCombinam() {
        Indicadores daVersao = totalDisponivel(new FiltroDasMetricas(null, versao1, null, null, null));
        assertThat(daVersao.taxaDeErros()).isEqualTo(new TaxaDeErros(2, 12, 1));
        assertThat(daVersao.fora().sinalizacoesSemSessao()).isEqualTo(1);

        Indicadores doCenarioETurma = totalDisponivel(new FiltroDasMetricas(cenario1, null, turma1, null, JUNHO));
        assertThat(doCenarioETurma.simulacao().uso().sessoes()).isEqualTo(1);
        assertThat(doCenarioETurma.controle().uso().sessoes()).isEqualTo(1);
        assertThat(doCenarioETurma.fora()).isEqualTo(new ForaDasMetricas(1, 1, 0, 0, 0, 0));

        Indicadores daSessao = totalDisponivel(new FiltroDasMetricas(null, null, null, s2, null));
        assertThat(daSessao.taxaDeErros()).isEqualTo(new TaxaDeErros(1, 4, 0));
    }

    /**
     * A sinalização confirmada de uma sessão que ainda não está em metrica_sessao, como a feita durante a aula e
     * confirmada antes do encerramento, aparece à parte quando o filtro não depende da sessão, e no grupo da versão.
     */
    @Test
    void confirmadaDeSessaoAindaNaoMedidaApareceAParte() {
        long emAndamento = base + 90;
        sinalizacao(37, emAndamento, versao3, "CONFIRMADA", "MODERADA");

        Indicadores daVersao = totalDisponivel(new FiltroDasMetricas(null, versao3, null, null, null));
        assertThat(daVersao.taxaDeErros()).isEqualTo(new TaxaDeErros(0, 0, 0));
        assertThat(daVersao.fora()).isEqualTo(new ForaDasMetricas(0, 0, 0, 0, 0, 1));

        List<GrupoMedido> porVersao = consulta.porRecorte(Recorte.VERSAO, new FiltroDasMetricas(null, versao3, null, null, null));
        assertThat(porVersao).singleElement().satisfies(
                grupo -> assertThat(grupo.indicadores().disponivel().fora().confirmadasDeSessoesAindaNaoMedidas()).isEqualTo(1));
    }

    /** Com turma, sessão ou período, ela fica de fora, porque não se sabe a turma nem o dia da sessão. */
    @Test
    void confirmadaDeSessaoAindaNaoMedidaNaoEntraComFiltroQueDependeDaSessao() {
        sinalizacao(37, base + 90, versao3, "CONFIRMADA", "MODERADA");

        assertThat(totalDisponivel(new FiltroDasMetricas(null, versao3, null, null, JUNHO)).fora())
                .isEqualTo(ForaDasMetricas.nada());
        assertThat(totalDisponivel(new FiltroDasMetricas(null, versao3, turma2, null, null)).fora())
                .isEqualTo(ForaDasMetricas.nada());
    }

    /** Quando a sessão chega às métricas, a sinalização dela passa a contar na taxa, e não mais à parte. */
    @Test
    void quandoASessaoChegaASinalizacaoEntraNaTaxa() {
        sinalizacao(37, s5, versao3, "CONFIRMADA", "MODERADA");

        Indicadores daVersao = totalDisponivel(new FiltroDasMetricas(null, versao3, null, null, null));
        assertThat(daVersao.fora().confirmadasDeSessoesAindaNaoMedidas()).isZero();
        assertThat(daVersao.taxaDeErros().confirmadas()).isEqualTo(1);
    }

    // ---------------------------------------------------------------------------------------------
    // Comparação (RN-30)
    // ---------------------------------------------------------------------------------------------

    /** Mesma versão e mesma série, com uma sessão de cada tipo, com nota e quiz. */
    @Test
    void comparacaoComAulaExpositiva() {
        List<ComparacaoComAulaExpositiva> comparacoes = comparacoesDisponiveis(FiltroDasMetricas.doPeriodo(JUNHO));

        assertThat(comparacoes).hasSize(1);
        ComparacaoComAulaExpositiva grupo = comparacoes.getFirst();
        assertThat(grupo.versaoId()).isEqualTo(versao1);
        assertThat(grupo.anoSerie()).isEqualTo("8º ano");
        assertThat(grupo.simulacao().sessoes()).isEqualTo(1);
        assertThat(grupo.simulacao().quiz().taxaDeAcerto().valor()).contains(new BigDecimal("0.7500"));
        assertThat(grupo.controle().quiz().taxaDeAcerto().valor()).contains(new BigDecimal("0.4000"));
    }

    @Test
    void semUmDosLadosNaoHaComparacao() {
        assertThat(comparacoesDisponiveis(new FiltroDasMetricas(null, versao3, null, null, JUNHO))).isEmpty();
    }

    // ---------------------------------------------------------------------------------------------
    // (d) Quem vê o quê
    // ---------------------------------------------------------------------------------------------

    /**
     * Na visão do professor, o mínimo vale para cada parte, e não para a soma. Junho tem 3 simulações, mas 1 aula
     * expositiva e 1 quiz de simulação: o total mostraria os números de uma aula só, e vem insuficiente, sem nenhum
     * número nem o que ficou de fora. Um dia com uma aula só também.
     */
    @Test
    void professorNaoVeAsPartesComMenosDoMinimo() {
        entrar("ROLE_PROFESSOR");

        assertThat(consulta.total(FiltroDasMetricas.doPeriodo(JUNHO))).isEqualTo(new Medicao.Insuficiente<>(3));
        var umDia = new Periodo(LocalDate.of(2001, 6, 11), LocalDate.of(2001, 6, 11));
        assertThat(consulta.total(FiltroDasMetricas.doPeriodo(umDia)))
                .as("uma aula só").isEqualTo(new Medicao.Insuficiente<>(3));
    }

    /** Três simulações com nota e quiz, e nenhuma aula expositiva: cada parte que existe tem o mínimo. */
    @Test
    void professorVeOTotalComOMinimoEmCadaParte() {
        tresSimulacoesComQuizEmAgosto();
        entrar("ROLE_PROFESSOR");

        Medicao<Indicadores> agosto = consulta.total(new FiltroDasMetricas(null, versao3, null, null, AGOSTO));

        assertThat(agosto).isInstanceOf(Medicao.Disponivel.class);
        assertThat(agosto.disponivel().simulacao().quiz().sessoes()).isEqualTo(3);
        assertThat(agosto.disponivel().controle().engajamento().sessoes()).isZero();
    }

    /** No recorte, cada grupo é medido por si: o que tem o mínimo em cada parte vem com os números. */
    @Test
    void professorVeCadaGrupoDoRecorteSoComOMinimoEmCadaParte() {
        tresSimulacoesComQuizEmAgosto();
        entrar("ROLE_PROFESSOR");

        // Em junho, nenhum grupo tem o mínimo em cada parte: nem o que ficou de fora aparece.
        List<GrupoMedido> porVersao = consulta.porRecorte(Recorte.VERSAO, FiltroDasMetricas.doPeriodo(JUNHO));
        assertThat(porVersao).extracting(GrupoMedido::id).containsExactly(versao1, versao2, versao3);
        assertThat(porVersao).extracting(GrupoMedido::indicadores).containsOnly(new Medicao.Insuficiente<>(3));
        List<GrupoMedido> porCenario = consulta.porRecorte(Recorte.CENARIO, FiltroDasMetricas.doPeriodo(JUNHO));
        assertThat(porCenario).extracting(GrupoMedido::id).containsExactly(cenario1, cenario2);
        assertThat(porCenario).extracting(GrupoMedido::indicadores).containsOnly(new Medicao.Insuficiente<>(3));

        assertThat(consulta.porRecorte(Recorte.VERSAO, FiltroDasMetricas.doPeriodo(AGOSTO))).singleElement()
                .satisfies(grupo -> {
                    assertThat(grupo.id()).isEqualTo(versao3);
                    assertThat(grupo.indicadores()).isInstanceOf(Medicao.Disponivel.class);
                });
    }

    /**
     * RN-30: o grupo com uma sessão de cada tipo existe e aparece, com a versão e a série, mas, na visão do professor,
     * cada lado precisa do mínimo para mostrar os números.
     */
    @Test
    void professorVeAComparacaoSoComOMinimoEmCadaLado() {
        entrar("ROLE_PROFESSOR");

        assertThat(consulta.comparacoes(FiltroDasMetricas.doPeriodo(JUNHO))).singleElement().satisfies(grupo -> {
            assertThat(grupo.versaoId()).isEqualTo(versao1);
            assertThat(grupo.anoSerie()).isEqualTo("8º ano");
            assertThat(grupo.comparacao()).isEqualTo(new Medicao.Insuficiente<>(3));
        });
    }

    /**
     * O recorte por turma não é do professor: desvio do RF-31, decidido pelo grupo e provisório, para o professor não
     * ver os números das turmas de colegas.
     */
    @Test
    void professorNaoVeORecortePorTurma() {
        entrar("ROLE_PROFESSOR");

        assertThatThrownBy(() -> consulta.porRecorte(Recorte.TURMA, FiltroDasMetricas.doPeriodo(JUNHO)))
                .isInstanceOf(AccessDeniedException.class);
    }

    /** Pelo mesmo motivo, o professor não filtra por turma em nenhuma porta, senão remontaria o recorte por turma. */
    @Test
    void professorNaoFiltraPorTurma() {
        entrar("ROLE_PROFESSOR");
        var daTurma = new FiltroDasMetricas(null, null, turma1, null, null);

        assertThatThrownBy(() -> consulta.total(daTurma)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> consulta.porRecorte(Recorte.VERSAO, daTurma)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> consulta.porRecorte(Recorte.CENARIO, daTurma))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> consulta.comparacoes(daTurma)).isInstanceOf(AccessDeniedException.class);
    }

    /** Quem também é curador vê tudo, com a visão completa, mesmo abaixo do mínimo e no recorte por turma. */
    @Test
    void comOsDoisPerfisVeComoCurador() {
        entrar("ROLE_PROFESSOR", "ROLE_CURADOR");

        assertThat(consulta.total(new FiltroDasMetricas(null, null, turma1, null, JUNHO)))
                .isInstanceOf(Medicao.Disponivel.class);
        assertThat(consulta.porRecorte(Recorte.TURMA, FiltroDasMetricas.doPeriodo(JUNHO)))
                .allMatch(grupo -> grupo.indicadores() instanceof Medicao.Disponivel);
        assertThat(consulta.comparacoes(FiltroDasMetricas.doPeriodo(JUNHO)))
                .allMatch(grupo -> grupo.comparacao() instanceof Medicao.Disponivel);
    }

    /** O professor não vê o recorte por sessão nem filtra por sessão. */
    @Test
    void professorNaoVeAsSessoes() {
        entrar("ROLE_PROFESSOR");
        var daSessao = new FiltroDasMetricas(null, null, null, s1, null);

        assertThatThrownBy(() -> consulta.porRecorte(Recorte.SESSAO, FiltroDasMetricas.doPeriodo(JUNHO)))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> consulta.total(daSessao)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> consulta.porRecorte(Recorte.TURMA, daSessao)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> consulta.comparacoes(daSessao)).isInstanceOf(AccessDeniedException.class);
    }

    @ParameterizedTest
    @EnumSource(Recorte.class)
    void administradorNaoVeNada(Recorte recorte) {
        entrar("ROLE_ADMINISTRADOR");

        assertThatThrownBy(() -> consulta.total(FiltroDasMetricas.nenhum())).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> consulta.porRecorte(recorte, FiltroDasMetricas.nenhum()))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> consulta.comparacoes(FiltroDasMetricas.nenhum()))
                .isInstanceOf(AccessDeniedException.class);
    }

    /**
     * O filtro nulo dá o mesmo erro para quem pode consultar, seja curador ou professor: a falta do filtro, e não uma
     * falha ao avaliar a regra de acesso. Quem não pode consultar continua recusado antes.
     */
    @ParameterizedTest
    @ValueSource(strings = {"ROLE_CURADOR", "ROLE_PROFESSOR"})
    void filtroNuloDaOMesmoErroParaQuemPodeConsultar(String perfil) {
        entrar(perfil);

        assertThatThrownBy(() -> consulta.total(null)).isInstanceOf(NullPointerException.class).hasMessage("filtro");
        assertThatThrownBy(() -> consulta.porRecorte(Recorte.VERSAO, null))
                .isInstanceOf(NullPointerException.class).hasMessage("filtro");
        assertThatThrownBy(() -> consulta.comparacoes(null))
                .isInstanceOf(NullPointerException.class).hasMessage("filtro");
    }

    @Test
    void filtroNuloContinuaRecusadoParaOAdministrador() {
        entrar("ROLE_ADMINISTRADOR");

        assertThatThrownBy(() -> consulta.total(null)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> consulta.porRecorte(Recorte.VERSAO, null)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> consulta.comparacoes(null)).isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void semUsuarioNaoVeNada() {
        SecurityContextHolder.clearContext();

        assertThatThrownBy(() -> consulta.total(FiltroDasMetricas.nenhum()))
                .isInstanceOf(AuthenticationCredentialsNotFoundException.class);
    }

    // ---------------------------------------------------------------------------------------------

    private void versao(long versao, long cenario) {
        jdbc.update("INSERT INTO metrica_versao VALUES (?, ?, now())", versao, cenario);
    }

    private long sessao(long deslocamento, long versao, long turma, String tipo, Integer nota, String contadores,
            String encerradaEm) {
        long id = base + deslocamento;
        Instant fim = Instant.parse(encerradaEm);
        jdbc.update("""
                INSERT INTO metrica_sessao VALUES (?, ?, ?, ?, ?, %s, ?, ?, ?)""".formatted(contadores),
                id, versao, turma, tipo, nota, utc(fim.minusSeconds(1800)), utc(fim), utc(fim));
        return id;
    }

    /** Três simulações da versão 3, com nota, contadores e quiz, em agosto, longe dos outros dados. */
    private void tresSimulacoesComQuizEmAgosto() {
        for (int dia = 1; dia <= 3; dia++) {
            long id = sessao(60 + dia, versao3, turma1, "SIMULACAO", 4, "5, 5, 900, 0", "2001-08-1" + dia + "T15:00:00Z");
            quiz(id, 20, 2, 40, 30);
        }
    }

    private void quiz(long sessao, int presentes, int questoes, int respostas, int acertos) {
        jdbc.update("INSERT INTO metrica_quiz VALUES (?, ?, ?, ?, ?, now())", sessao, presentes, questoes, respostas,
                acertos);
    }

    private void sinalizacao(long deslocamento, Long sessao, long versao, String situacao, String gravidade) {
        boolean triada = !"PENDENTE".equals(situacao);
        jdbc.update("""
                INSERT INTO metrica_sinalizacao VALUES (?, ?, ?, ?, ?, now(), %s, now())""".formatted(
                        triada ? "now()" : "NULL"),
                base + deslocamento, sessao, versao, situacao, gravidade);
    }

    private static Object utc(Instant instante) {
        return instante.atOffset(ZoneOffset.UTC);
    }

    private static void entrar(String... perfis) {
        SecurityContextHolder.getContext().setAuthentication(new TestingAuthenticationToken("alguem", null, perfis));
    }

    /** Na visão completa do curador, todo resultado vem disponível. */
    private Indicadores totalDisponivel(FiltroDasMetricas filtro) {
        return consulta.total(filtro).disponivel();
    }

    private List<ComparacaoComAulaExpositiva> comparacoesDisponiveis(FiltroDasMetricas filtro) {
        return consulta.comparacoes(filtro).stream().map(grupo -> grupo.comparacao().disponivel()).toList();
    }
}
