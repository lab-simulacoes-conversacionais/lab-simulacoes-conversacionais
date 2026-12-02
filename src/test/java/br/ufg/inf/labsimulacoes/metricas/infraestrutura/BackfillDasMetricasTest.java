package br.ufg.inf.labsimulacoes.metricas.infraestrutura;

import static org.assertj.core.api.Assertions.assertThat;

import br.ufg.inf.labsimulacoes.InfraestruturaDeTeste;
import br.ufg.inf.labsimulacoes.sessoes.DadosDeSessao;
import com.zaxxer.hikari.HikariDataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationVersion;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ScriptUtils;

/**
 * RF-31: a migration de backfill leva às tabelas metrica_* o que já existia antes dos ouvintes. Num banco novo, no
 * mesmo container, o Flyway migra até a versão anterior ao backfill; os dados antigos entram em SQL, como a aplicação
 * os deixou, com duas linhas em metrica_* como se tivessem vindo de eventos; e só então o Flyway migra até a última.
 * O banco dos outros testes não é tocado.
 */
@SpringBootTest
@Import(InfraestruturaDeTeste.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class BackfillDasMetricasTest {

    /** A versão das tabelas de Métricas, a última antes do backfill. */
    static final String ANTES_DO_BACKFILL = "20261202.1000";

    static final String BACKFILL = "db/migration/V20261202_2000__backfill_das_metricas.sql";

    private static final Instant T = Instant.parse("2026-11-20T13:00:00Z");

    @Autowired
    private DataSource principal;

    private String banco;
    private DataSource novo;
    private JdbcTemplate jdbc;

    private long professora;
    private long curadora;
    private long versaoA;
    private long versaoA2;
    private long versaoB;
    private long versaoEmRascunho;
    private long turma1;
    private long turma2;
    /** Encerradas: com nota e contadores, sem nota, antiga, de controle, com contadores pela metade e já nas métricas. */
    private long comTudo;
    private long semNota;
    private long antiga;
    private long controle;
    private long contadoresPelaMetade;
    private long jaNasMetricas;
    private long emAndamento;
    private final Map<String, Long> sinalizacoes = new HashMap<>();

    @BeforeAll
    void migrarComDadosAntigos() {
        criarBancoNovo();
        flyway(MigrationVersion.fromVersion(ANTES_DO_BACKFILL)).migrate();
        inserirDadosAntigos();
        inserirLinhasQueVieramDeEventos();
        flyway(MigrationVersion.LATEST).migrate();
    }

    @AfterAll
    void apagarBancoNovo() {
        new JdbcTemplate(principal).execute("DROP DATABASE IF EXISTS " + banco + " WITH (FORCE)");
    }

    // ---------------------------------------------------------------------------------------------
    // (a) e (b) metrica_sessao
    // ---------------------------------------------------------------------------------------------

    /** (b) Só as encerradas entram; a sessão em andamento entra pelo evento, quando for encerrada. */
    @Test
    void soAsSessoesEncerradasEntram() {
        assertThat(jdbc.queryForList("SELECT sessao_id FROM metrica_sessao ORDER BY sessao_id", Long.class))
                .containsExactly(comTudo, semNota, antiga, controle, contadoresPelaMetade, jaNasMetricas)
                .doesNotContain(emAndamento);
    }

    @Test
    void sessaoEncerradaEntraComoOSessaoEncerrada() {
        Map<String, Object> linha = sessao(comTudo);

        assertThat(linha)
                .containsEntry("versao_id", versaoA)
                .containsEntry("turma_id", turma1)
                .containsEntry("tipo", "SIMULACAO")
                .containsEntry("engajamento", 4)
                .containsEntry("perguntas_turma", 5)
                .containsEntry("respostas_ia", 4)
                .containsEntry("duracao_efetiva_seg", 1500)
                .containsEntry("tempo_pausa_seg", 300);
        assertThat(instante(linha, "iniciada_em")).isEqualTo(T);
        assertThat(instante(linha, "encerrada_em")).isEqualTo(T.plus(Duration.ofMinutes(30)));
        assertThat(instante(linha, "atualizado_em")).as("o momento do retrato é o encerramento")
                .isEqualTo(T.plus(Duration.ofMinutes(30)));
    }

    /** RN-28: sem a nota, entra com a nota nula e os contadores; a consulta a deixa de fora. */
    @Test
    void sessaoSemNotaEntraComANotaNula() {
        assertThat(sessao(semNota))
                .containsEntry("engajamento", null)
                .containsEntry("perguntas_turma", 3)
                .containsEntry("respostas_ia", 2);
    }

    /** A sessão antiga e a de contadores pela metade entram sem nenhum contador, sem estimar nada. */
    @Test
    void sessaoSemTodosOsContadoresEntraSemNenhum() {
        for (long id : List.of(antiga, contadoresPelaMetade)) {
            assertThat(sessao(id))
                    .containsEntry("perguntas_turma", null)
                    .containsEntry("respostas_ia", null)
                    .containsEntry("duracao_efetiva_seg", null)
                    .containsEntry("tempo_pausa_seg", null);
        }
        assertThat(sessao(contadoresPelaMetade)).as("a nota fica").containsEntry("engajamento", 2);
    }

    @Test
    void sessaoDeControleEntraComOTipo() {
        assertThat(sessao(controle))
                .containsEntry("tipo", "CONTROLE")
                .containsEntry("engajamento", 3)
                .containsEntry("respostas_ia", 0)
                .containsEntry("duracao_efetiva_seg", 2700);
    }

    // ---------------------------------------------------------------------------------------------
    // (a) metrica_quiz
    // ---------------------------------------------------------------------------------------------

    /**
     * O quiz corrigido entra como ficou: a soma das questões aplicadas, o acerto pela alternativa correta e o momento
     * da correção. O da sessão em andamento entra também, como o ouvinte faz.
     */
    @Test
    void quizEntraComASomaDasQuestoesAplicadas() {
        assertThat(jdbc.queryForList("SELECT sessao_id FROM metrica_quiz ORDER BY sessao_id", Long.class))
                .containsExactly(comTudo, emAndamento);
        Map<String, Object> corrigido = quiz(comTudo);
        assertThat(corrigido)
                .containsEntry("presentes", 24)
                .containsEntry("questoes", 1)
                .containsEntry("respostas", 24)
                .containsEntry("acertos", 17);
        assertThat(instante(corrigido, "registrado_em")).isEqualTo(T.plus(Duration.ofHours(2)));
        assertThat(quiz(emAndamento))
                .containsEntry("presentes", 20)
                .containsEntry("questoes", 2)
                .containsEntry("respostas", 40)
                .containsEntry("acertos", 15);
    }

    // ---------------------------------------------------------------------------------------------
    // (a) metrica_sinalizacao e metrica_versao
    // ---------------------------------------------------------------------------------------------

    @Test
    void sinalizacoesEntramComASituacaoEAGravidadeFinal() {
        assertThat(sinalizacao("pendente"))
                .containsEntry("sessao_id", comTudo)
                .containsEntry("situacao", "PENDENTE")
                .containsEntry("gravidade_final", null)
                .containsEntry("triada_em", null);
        assertThat(instante(sinalizacao("pendente"), "atualizado_em")).isEqualTo(T.plus(Duration.ofMinutes(10)));
        assertThat(sinalizacao("leve")).containsEntry("situacao", "CONFIRMADA").containsEntry("gravidade_final", "LEVE");
        assertThat(sinalizacao("moderada")).containsEntry("gravidade_final", "MODERADA");
        assertThat(sinalizacao("descartada"))
                .containsEntry("situacao", "DESCARTADA")
                .containsEntry("gravidade_final", null);
        Map<String, Object> semSessao = sinalizacao("semSessao");
        assertThat(semSessao)
                .containsEntry("sessao_id", null)
                .containsEntry("versao_id", versaoA)
                .containsEntry("gravidade_final", "GRAVE");
        assertThat(instante(semSessao, "registrada_em")).isEqualTo(T.plus(Duration.ofMinutes(10)));
        assertThat(instante(semSessao, "atualizado_em")).as("o mais novo entre o registro e a triagem")
                .isEqualTo(T.plus(Duration.ofDays(1)));
    }

    /** Todas as versões que já foram aprovadas, inclusive a substituída por uma mais nova; o rascunho não. */
    @Test
    void versoesAprovadasEntramComOCenario() {
        Map<Long, Long> cenarioDaVersao = jdbc.queryForList("SELECT versao_id, cenario_id FROM metrica_versao").stream()
                .collect(Collectors.toMap(linha -> (Long) linha.get("versao_id"), linha -> (Long) linha.get("cenario_id")));

        assertThat(cenarioDaVersao).containsOnlyKeys(versaoA, versaoA2, versaoB).doesNotContainKey(versaoEmRascunho);
        assertThat(cenarioDaVersao.get(versaoA)).isEqualTo(cenarioDaVersao.get(versaoA2));
        assertThat(cenarioDaVersao.get(versaoB)).isNotEqualTo(cenarioDaVersao.get(versaoA));
        assertThat(jdbc.queryForObject("SELECT atualizado_em FROM metrica_versao WHERE versao_id = ?", Timestamp.class,
                        versaoA2).toInstant())
                .isEqualTo(T.plus(Duration.ofDays(3)));
    }

    // ---------------------------------------------------------------------------------------------
    // (c), (d) e (e)
    // ---------------------------------------------------------------------------------------------

    /** (c) RN-31: nenhuma coluna de pessoa nas tabelas preenchidas pelo backfill. */
    @Test
    void nenhumaColunaDePessoa() {
        assertThat(jdbc.queryForList("""
                SELECT table_name || '.' || column_name FROM information_schema.columns
                WHERE table_schema = 'public' AND table_name LIKE 'metrica\\_%'
                  AND column_name ~* '(professor|docente|usuario|autor|curador|sinalizado|triada_por|perfil)'""",
                String.class)).isEmpty();
    }

    /** (d) A linha que um ouvinte já gravou fica como estava: o backfill não a sobrescreve. */
    @Test
    void linhaQueVeioDeEventoNaoESobrescrita() {
        Map<String, Object> sessao = sessao(jaNasMetricas);
        assertThat(sessao).containsEntry("respostas_ia", 11);
        assertThat(instante(sessao, "atualizado_em")).isEqualTo(T.plus(Duration.ofMinutes(30)).plusSeconds(20));
        assertThat(sinalizacao("grave"))
                .as("só a triagem tinha chegado")
                .containsEntry("sessao_id", null)
                .containsEntry("registrada_em", null)
                .containsEntry("gravidade_final", "GRAVE");
    }

    /** (e) Rodar o backfill de novo não muda nenhuma linha. */
    @Test
    void rodarDeNovoNaoMudaNada() throws SQLException {
        Map<String, List<Map<String, Object>>> antes = tabelas();

        try (Connection conexao = novo.getConnection()) {
            ScriptUtils.executeSqlScript(conexao, new ClassPathResource(BACKFILL));
        }

        assertThat(tabelas()).isEqualTo(antes);
    }

    // ---------------------------------------------------------------------------------------------
    // Montagem
    // ---------------------------------------------------------------------------------------------

    private void criarBancoNovo() {
        banco = "metricas_backfill_" + System.nanoTime();
        new JdbcTemplate(principal).execute("CREATE DATABASE " + banco);
        HikariDataSource hikari;
        try {
            hikari = principal.unwrap(HikariDataSource.class);
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
        String url = hikari.getJdbcUrl().replaceFirst("/[^/?]+(\\?|$)", "/" + banco + "$1");
        novo = new DriverManagerDataSource(url, hikari.getUsername(), hikari.getPassword());
        jdbc = new JdbcTemplate(novo);
    }

    /** Como o Flyway da aplicação está configurado (application.properties). */
    private Flyway flyway(MigrationVersion alvo) {
        return Flyway.configure()
                .dataSource(novo)
                .locations("classpath:db/migration")
                .outOfOrder(true)
                .ignoreMigrationPatterns("*:future")
                .target(alvo)
                .load();
    }

    private void inserirDadosAntigos() {
        var dados = new DadosDeSessao(jdbc);
        professora = dados.idDe(dados.usuario("PROFESSOR"));
        curadora = dados.idDe(dados.usuario("CURADOR"));
        turma1 = dados.turma();
        turma2 = dados.turma();
        var cenarioA = dados.cenarioAprovadoComQuiz(professora, curadora);
        versaoA = cenarioA.versaoId();
        // A versão 2 do mesmo cenário, aprovada depois: a 1 continua aprovada, substituída.
        versaoA2 = jdbc.queryForObject("""
                INSERT INTO cenario_versao (cenario_id, numero, status, titulo, conteudo, criado_por_id, aprovado_por_id,
                                            aprovado_em)
                VALUES (?, 2, 'APROVADA', 'Versão 2', '{}'::jsonb, ?, ?, ?) RETURNING id""",
                Long.class, cenarioA.cenarioId(), professora, curadora, utc(T.plus(Duration.ofDays(3))));
        versaoB = dados.cenarioAprovado(professora, curadora).versaoId();
        versaoEmRascunho = jdbc.queryForObject(
                "SELECT id FROM cenario_versao WHERE cenario_id = ?", Long.class, dados.cenarioEmRascunho(professora));

        Instant fim = T.plus(Duration.ofMinutes(30));
        comTudo = sessao(turma1, "SIMULACAO", "ENCERRADA", 4, "5, 4, 1500, 300", fim);
        semNota = sessao(turma1, "SIMULACAO", "ENCERRADA", null, "3, 2, 900, 0", fim);
        antiga = sessao(turma2, "SIMULACAO", "ENCERRADA", null, "NULL, NULL, NULL, NULL", fim);
        controle = sessao(turma2, "CONTROLE", "ENCERRADA", 3, "0, 0, 2700, 0", fim);
        contadoresPelaMetade = sessao(turma2, "SIMULACAO", "ENCERRADA", 2, "2, NULL, NULL, NULL", fim);
        jaNasMetricas = sessao(turma1, "SIMULACAO", "ENCERRADA", 5, "10, 10, 1600, 0", fim);
        emAndamento = sessao(turma1, "SIMULACAO", "EM_ANDAMENTO", null, "NULL, NULL, NULL, NULL", null);

        // Quiz registrado e depois corrigido, como a AplicacaoDoQuiz grava: as contagens antigas saem antes.
        presentes(comTudo, 25);
        contagens(comTudo, 1, T.plus(Duration.ofHours(1)), 18, 4, 2, 1);
        contagens(comTudo, 2, T.plus(Duration.ofHours(1)), 10, 5, 5, 5);
        jdbc.update("DELETE FROM resultado_quiz WHERE sessao_id = ?", comTudo);
        presentes(comTudo, 24);
        contagens(comTudo, 1, T.plus(Duration.ofHours(2)), 17, 4, 2, 1);
        // Quiz registrado na sessão ainda aberta.
        presentes(emAndamento, 20);
        contagens(emAndamento, 1, T.plus(Duration.ofHours(3)), 5, 5, 5, 5);
        contagens(emAndamento, 3, T.plus(Duration.ofHours(3)), 10, 4, 3, 3);

        sinalizar("pendente", comTudo, "PENDENTE", null);
        sinalizar("leve", comTudo, "CONFIRMADA", "LEVE");
        sinalizar("moderada", comTudo, "CONFIRMADA", "MODERADA");
        sinalizar("grave", comTudo, "CONFIRMADA", "GRAVE");
        sinalizar("descartada", comTudo, "DESCARTADA", null);
        sinalizar("semSessao", null, "CONFIRMADA", "GRAVE");
    }

    /** (d) Duas linhas como os ouvintes as deixariam: a resposta tardia na sessão e só a triagem na sinalização. */
    private void inserirLinhasQueVieramDeEventos() {
        Instant fim = T.plus(Duration.ofMinutes(30));
        jdbc.update("""
                INSERT INTO metrica_sessao VALUES (?, ?, ?, 'SIMULACAO', 5, 10, 11, 1600, 0, ?, ?, ?)""",
                jaNasMetricas, versaoA, turma1, utc(T), utc(fim), utc(fim.plusSeconds(20)));
        jdbc.update("""
                INSERT INTO metrica_sinalizacao
                    (sinalizacao_id, sessao_id, versao_id, situacao, gravidade_final, registrada_em, triada_em,
                     atualizado_em)
                VALUES (?, NULL, ?, 'CONFIRMADA', 'GRAVE', NULL, ?, ?)""",
                sinalizacoes.get("grave"), versaoA, utc(T.plus(Duration.ofDays(1))), utc(T.plus(Duration.ofDays(1))));
    }

    private long sessao(long turma, String tipo, String status, Integer nota, String contadores, Instant fim) {
        return jdbc.queryForObject("""
                INSERT INTO sessao (professor_id, turma_id, cenario_versao_id, limite_perguntas, tipo, status, engajamento,
                                    perguntas_turma, respostas_ia, duracao_efetiva_seg, tempo_pausa_seg, iniciada_em,
                                    encerrada_em)
                VALUES (?, ?, ?, 40, ?, ?, ?, %s, ?, ?) RETURNING id""".formatted(contadores),
                Long.class, professora, turma, versaoA, tipo, status, nota, utc(T), fim == null ? null : utc(fim));
    }

    private void presentes(long sessao, int presentes) {
        jdbc.update("UPDATE sessao SET presentes = ? WHERE id = ?", presentes, sessao);
    }

    /** As quatro contagens de uma questão, na ordem das alternativas; a correta é a primeira, como no DadosDeSessao. */
    private void contagens(long sessao, int questao, Instant em, int... porAlternativa) {
        for (int alternativa = 1; alternativa <= 4; alternativa++) {
            jdbc.update("""
                    INSERT INTO resultado_quiz (sessao_id, alternativa_id, quantidade, registrado_em)
                    SELECT ?, a.id, ?, ? FROM alternativa a JOIN questao q ON q.id = a.questao_id
                    WHERE q.cenario_versao_id = ? AND q.ordem = ? AND a.ordem = ?""",
                    sessao, porAlternativa[alternativa - 1], utc(em), versaoA, questao, alternativa);
        }
    }

    /** Como a Auditoria grava; a triada tem quem triou e quando, um dia depois do registro. */
    private void sinalizar(String nome, Long sessao, String status, String gravidadeFinal) {
        boolean triada = !"PENDENTE".equals(status);
        sinalizacoes.put(nome, jdbc.queryForObject("""
                INSERT INTO sinalizacao (sessao_id, sessao_iniciada_em, sessao_professor_id, cenario_versao_id, pergunta,
                                         resposta, respondida_em, tipo, gravidade_percebida, justificativa,
                                         sinalizado_por_id, perfil, status, criada_em, gravidade_final, triada_por_id,
                                         triada_em)
                VALUES (?, ?, ?, ?, 'Pergunta', 'Resposta', ?, 'ERRO_HISTORICO', 'GRAVE', 'Justificativa', ?,
                        'PROFESSOR', ?, ?, ?, ?, ?) RETURNING id""",
                Long.class, sessao, utc(T), professora, versaoA, utc(T.plus(Duration.ofMinutes(5))), professora, status,
                utc(T.plus(Duration.ofMinutes(10))), gravidadeFinal, triada ? curadora : null,
                triada ? utc(T.plus(Duration.ofDays(1))) : null));
    }

    // ---------------------------------------------------------------------------------------------

    private Map<String, Object> sessao(long id) {
        return jdbc.queryForMap("""
                SELECT versao_id, turma_id, tipo, engajamento::int AS engajamento, perguntas_turma, respostas_ia,
                       duracao_efetiva_seg, tempo_pausa_seg, iniciada_em, encerrada_em, atualizado_em
                FROM metrica_sessao WHERE sessao_id = ?""", id);
    }

    private Map<String, Object> quiz(long sessao) {
        return jdbc.queryForMap(
                "SELECT presentes, questoes, respostas, acertos, registrado_em FROM metrica_quiz WHERE sessao_id = ?",
                sessao);
    }

    private Map<String, Object> sinalizacao(String nome) {
        return jdbc.queryForMap("""
                SELECT sessao_id, versao_id, situacao, gravidade_final, registrada_em, triada_em, atualizado_em
                FROM metrica_sinalizacao WHERE sinalizacao_id = ?""", sinalizacoes.get(nome));
    }

    private Map<String, List<Map<String, Object>>> tabelas() {
        return Map.of(
                "metrica_sessao", jdbc.queryForList("SELECT * FROM metrica_sessao ORDER BY sessao_id"),
                "metrica_quiz", jdbc.queryForList("SELECT * FROM metrica_quiz ORDER BY sessao_id"),
                "metrica_sinalizacao", jdbc.queryForList("SELECT * FROM metrica_sinalizacao ORDER BY sinalizacao_id"),
                "metrica_versao", jdbc.queryForList("SELECT * FROM metrica_versao ORDER BY versao_id"));
    }

    private static Instant instante(Map<String, Object> linha, String coluna) {
        return ((Timestamp) linha.get(coluna)).toInstant();
    }

    private static Object utc(Instant instante) {
        return instante.atOffset(ZoneOffset.UTC);
    }
}
