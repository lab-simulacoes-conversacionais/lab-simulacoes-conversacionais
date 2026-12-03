package br.ufg.inf.labsimulacoes.metricas.infraestrutura;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import br.ufg.inf.labsimulacoes.InfraestruturaDeTeste;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

/**
 * RF-31: as tabelas do read model de Métricas e o que o próprio banco garante a elas. Cada teste desfaz o que
 * gravou. Cada recusa roda numa execução própria, porque o primeiro comando recusado aborta a transação, e confere
 * o nome da restrição que barrou, para um CHECK não passar por outro.
 */
@SpringBootTest
@Import(InfraestruturaDeTeste.class)
@Transactional
class EsquemaDasMetricasTest {

    private static final List<String> TABELAS =
            List.of("metrica_quiz", "metrica_sessao", "metrica_sinalizacao", "metrica_versao");

    /** RN-31: nenhum nome de coluna que aponte para uma pessoa. */
    private static final String COLUNA_DE_PESSOA = "(professor|docente|usuario|autor)";

    @Autowired
    private JdbcTemplate jdbc;

    // ---------------------------------------------------------------------------------------------
    // Forma das tabelas
    // ---------------------------------------------------------------------------------------------

    @Test
    void migrationCriaAsTabelasDasMetricas() {
        assertThat(tabelasDasMetricas()).containsExactlyElementsOf(TABELAS);
    }

    /** Métricas não depende do esquema dos outros módulos: nenhuma chave estrangeira. */
    @Test
    void nenhumaChaveEstrangeira() {
        assertThat(jdbc.queryForList("""
                SELECT table_name || '.' || constraint_name FROM information_schema.table_constraints
                WHERE table_schema = 'public' AND table_name LIKE 'metrica\\_%' AND constraint_type = 'FOREIGN KEY'""",
                String.class)).isEmpty();
    }

    @Test
    void datasSaoTimestamptz() {
        assertThat(jdbc.queryForList("""
                SELECT table_name || '.' || column_name || ' ' || data_type FROM information_schema.columns
                WHERE table_schema = 'public' AND table_name LIKE 'metrica\\_%'
                  AND (column_name LIKE '%\\_em' OR data_type LIKE 'timestamp%' OR data_type = 'date')
                ORDER BY 1""", String.class))
                .containsExactly(
                        "metrica_quiz.registrado_em timestamp with time zone",
                        "metrica_sessao.atualizado_em timestamp with time zone",
                        "metrica_sessao.encerrada_em timestamp with time zone",
                        "metrica_sessao.iniciada_em timestamp with time zone",
                        "metrica_sinalizacao.atualizado_em timestamp with time zone",
                        "metrica_sinalizacao.registrada_em timestamp with time zone",
                        "metrica_sinalizacao.triada_em timestamp with time zone",
                        "metrica_versao.atualizado_em timestamp with time zone");
    }

    /** Só as chaves e os índices dos recortes: por turma, por versão, pelo período e pela sessão da sinalização. */
    @Test
    void soOsIndicesQueOsRecortesUsam() {
        assertThat(jdbc.queryForList(
                        "SELECT indexname FROM pg_indexes WHERE schemaname = 'public' AND tablename LIKE 'metrica\\_%'"
                                + " ORDER BY indexname",
                        String.class))
                .containsExactly(
                        "ix_metrica_sessao_encerrada_em",
                        "ix_metrica_sessao_turma",
                        "ix_metrica_sessao_versao",
                        "ix_metrica_sinalizacao_sessao",
                        "pk_metrica_quiz",
                        "pk_metrica_sessao",
                        "pk_metrica_sinalizacao",
                        "pk_metrica_versao");
    }

    // ---------------------------------------------------------------------------------------------
    // RN-31: nenhuma coluna de professor
    // ---------------------------------------------------------------------------------------------

    /** RN-31: os indicadores não ranqueiam professores, e nenhuma tabela de Métricas guarda quem conduziu. */
    @Test
    void nenhumaColunaDeProfessorNemDeUsuario() {
        exigirSemColunaDePessoa();
    }

    /**
     * Prova de que a conferência acima detecta: uma tabela de brincadeira com o mesmo prefixo, criada e desfeita
     * nesta transação, faz a mesma conferência falhar, apontando cada coluna.
     */
    @Test
    void conferenciaDeColunasDetectaUmaColunaDePessoa() {
        jdbc.execute("""
                CREATE TABLE metrica_brincadeira (
                    sessao_id BIGINT, professor_id BIGINT, docente TEXT, usuario_id BIGINT, autor_id BIGINT,
                    turma_id BIGINT)""");

        assertThatThrownBy(this::exigirSemColunaDePessoa)
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("metrica_brincadeira.professor_id")
                .hasMessageContaining("metrica_brincadeira.docente")
                .hasMessageContaining("metrica_brincadeira.usuario_id")
                .hasMessageContaining("metrica_brincadeira.autor_id")
                .message().doesNotContain("turma_id").doesNotContain("sessao_id");
    }

    // ---------------------------------------------------------------------------------------------
    // Recusas, cada uma com o nome da restrição
    // ---------------------------------------------------------------------------------------------

    static Stream<Arguments> recusas() {
        return Stream.of(
                // metrica_sessao
                recusa("tipo desconhecido", sessao("'OUTRO'", "3", "5, 4, 1500, 300"), "ck_metrica_sessao_tipo"),
                recusa("engajamento 0", sessao("'SIMULACAO'", "0", "5, 4, 1500, 300"), "ck_metrica_sessao_engajamento"),
                recusa("engajamento 6", sessao("'SIMULACAO'", "6", "5, 4, 1500, 300"), "ck_metrica_sessao_engajamento"),
                recusa("só as perguntas faltando", sessao("'SIMULACAO'", "3", "NULL, 4, 1500, 300"),
                        "ck_metrica_sessao_contadores_juntos"),
                recusa("só o tempo em pausa preenchido", sessao("'SIMULACAO'", "3", "NULL, NULL, NULL, 300"),
                        "ck_metrica_sessao_contadores_juntos"),
                recusa("perguntas negativas", sessao("'SIMULACAO'", "3", "-1, 4, 1500, 300"),
                        "ck_metrica_sessao_contadores_nao_negativos"),
                recusa("respostas negativas", sessao("'SIMULACAO'", "3", "5, -1, 1500, 300"),
                        "ck_metrica_sessao_contadores_nao_negativos"),
                recusa("duração negativa", sessao("'SIMULACAO'", "3", "5, 4, -1, 300"),
                        "ck_metrica_sessao_contadores_nao_negativos"),
                recusa("pausa negativa", sessao("'SIMULACAO'", "3", "5, 4, 1500, -1"),
                        "ck_metrica_sessao_contadores_nao_negativos"),
                // metrica_quiz
                recusa("sem presentes", quiz("0, 2, 0, 0"), "ck_metrica_quiz_presentes_e_questoes"),
                recusa("sem questões", quiz("10, 0, 0, 0"), "ck_metrica_quiz_presentes_e_questoes"),
                recusa("respostas negativas no quiz", quiz("10, 2, -1, 0"), "ck_metrica_quiz_acertos"),
                recusa("acertos negativos", quiz("10, 2, 5, -1"), "ck_metrica_quiz_acertos"),
                recusa("acertos além das respostas", quiz("10, 2, 5, 6"), "ck_metrica_quiz_acertos"),
                recusa("respostas além dos presentes", quiz("10, 2, 21, 0"),
                        "ck_metrica_quiz_respostas_ate_os_presentes"),
                // metrica_sinalizacao
                recusa("situação desconhecida", sinalizacao("'TRIADA'", "NULL", "now()"),
                        "ck_metrica_sinalizacao_situacao"),
                recusa("gravidade desconhecida", sinalizacao("'CONFIRMADA'", "'CRITICA'", "now()"),
                        "ck_metrica_sinalizacao_gravidade"),
                recusa("confirmada sem gravidade", sinalizacao("'CONFIRMADA'", "NULL", "now()"),
                        "ck_metrica_sinalizacao_gravidade_so_confirmada"),
                recusa("descartada com gravidade", sinalizacao("'DESCARTADA'", "'GRAVE'", "now()"),
                        "ck_metrica_sinalizacao_gravidade_so_confirmada"),
                recusa("pendente com gravidade", sinalizacao("'PENDENTE'", "'LEVE'", "NULL"),
                        "ck_metrica_sinalizacao_gravidade_so_confirmada"),
                recusa("pendente com triagem", sinalizacao("'PENDENTE'", "NULL", "now()"),
                        "ck_metrica_sinalizacao_triagem"),
                recusa("confirmada sem triagem", sinalizacao("'CONFIRMADA'", "'GRAVE'", "NULL"),
                        "ck_metrica_sinalizacao_triagem"),
                recusa("descartada sem triagem", sinalizacao("'DESCARTADA'", "NULL", "NULL"),
                        "ck_metrica_sinalizacao_triagem"));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("recusas")
    void valorInvalidoERecusadoPelaRestricaoCerta(String caso, String insercao, String restricao) {
        assertThatThrownBy(() -> jdbc.update(insercao))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("\"" + restricao + "\"");
    }

    /** A chave natural de cada tabela: o upsert dos ouvintes depende dela. */
    static Stream<Arguments> duplicadas() {
        return Stream.of(
                Arguments.of("metrica_sessao", sessao("'SIMULACAO'", "3", "5, 4, 1500, 300"), "pk_metrica_sessao"),
                Arguments.of("metrica_quiz", quiz("10, 2, 20, 15"), "pk_metrica_quiz"),
                Arguments.of("metrica_sinalizacao", sinalizacao("'PENDENTE'", "NULL", "NULL"),
                        "pk_metrica_sinalizacao"),
                Arguments.of("metrica_versao", "INSERT INTO metrica_versao VALUES (-20, 200, now())",
                        "pk_metrica_versao"));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("duplicadas")
    void chaveNaturalRecusaDuplicado(String tabela, String insercao, String restricao) {
        jdbc.update(insercao);

        assertThatThrownBy(() -> jdbc.update(insercao))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("\"" + restricao + "\"");
    }

    // ---------------------------------------------------------------------------------------------
    // Valores válidos
    // ---------------------------------------------------------------------------------------------

    @Test
    void sessaoAceitaOsValoresQueODominioAceita() {
        assertThatCode(() -> {
            jdbc.update(sessao(-1, "'SIMULACAO'", "1", "5, 4, 1500, 300"));
            jdbc.update(sessao(-2, "'SIMULACAO'", "5", "0, 0, 0, 0"));
            jdbc.update(sessao(-3, "'CONTROLE'", "3", "0, 0, 2700, 0"));
            // RN-28: sem a nota, gravada do mesmo jeito; fica fora na consulta.
            jdbc.update(sessao(-4, "'SIMULACAO'", "NULL", "5, 4, 1500, 300"));
            // Encerrada antes do RF-29: sem nota e sem nenhum contador.
            jdbc.update(sessao(-5, "'SIMULACAO'", "NULL", "NULL, NULL, NULL, NULL"));
        }).doesNotThrowAnyException();
        assertThat(contar("metrica_sessao", "sessao_id")).isEqualTo(5);
    }

    @Test
    void quizAceitaOsLimites() {
        assertThatCode(() -> {
            jdbc.update(quiz(-1, "10, 2, 20, 20"));
            jdbc.update(quiz(-2, "10, 2, 0, 0"));
            jdbc.update(quiz(-3, "1, 1, 1, 0"));
        }).doesNotThrowAnyException();
        assertThat(contar("metrica_quiz", "sessao_id")).isEqualTo(3);
    }

    @Test
    void sinalizacaoAceitaCadaSituacaoETriagemAntesDoRegistro() {
        assertThatCode(() -> {
            jdbc.update(sinalizacao(-1, "'PENDENTE'", "NULL", "NULL"));
            jdbc.update(sinalizacao(-2, "'CONFIRMADA'", "'LEVE'", "now()"));
            jdbc.update(sinalizacao(-3, "'CONFIRMADA'", "'MODERADA'", "now()"));
            jdbc.update(sinalizacao(-4, "'CONFIRMADA'", "'GRAVE'", "now()"));
            jdbc.update(sinalizacao(-5, "'DESCARTADA'", "NULL", "now()"));
            // A triagem chegou antes do registro: ainda sem a sessão e sem a data do registro.
            jdbc.update("""
                    INSERT INTO metrica_sinalizacao
                        (sinalizacao_id, sessao_id, versao_id, situacao, gravidade_final, registrada_em, triada_em,
                         atualizado_em)
                    VALUES (-6, NULL, 20, 'CONFIRMADA', 'GRAVE', NULL, now(), now())""");
        }).doesNotThrowAnyException();
        assertThat(contar("metrica_sinalizacao", "sinalizacao_id")).isEqualTo(6);
    }

    // ---------------------------------------------------------------------------------------------

    private List<String> tabelasDasMetricas() {
        return jdbc.queryForList("""
                SELECT table_name FROM information_schema.tables
                WHERE table_schema = 'public' AND table_name LIKE 'metrica\\_%' ORDER BY table_name""", String.class);
    }

    /** Falha apontando cada coluna de uma tabela metrica_* cujo nome lembre uma pessoa (RN-31). */
    private void exigirSemColunaDePessoa() {
        assertThat(tabelasDasMetricas()).as("as tabelas conferidas").isNotEmpty();
        List<String> suspeitas = jdbc.queryForList("""
                SELECT table_name || '.' || column_name FROM information_schema.columns
                WHERE table_schema = 'public' AND table_name LIKE 'metrica\\_%' AND column_name ~* ?
                ORDER BY 1""", String.class, COLUNA_DE_PESSOA);
        assertThat(suspeitas).as("RN-31: colunas de professor ou de usuário nas tabelas de métricas").isEmpty();
    }

    /** As linhas deste teste: ids negativos, que nenhuma sequência gera, para não se misturar com os outros testes. */
    private int contar(String tabela, String chave) {
        return jdbc.queryForObject("SELECT count(*) FROM " + tabela + " WHERE " + chave + " < 0", Integer.class);
    }

    private static Arguments recusa(String caso, String insercao, String restricao) {
        return Arguments.of(caso, insercao, restricao);
    }

    private static String sessao(String tipo, String engajamento, String contadores) {
        return sessao(-1, tipo, engajamento, contadores);
    }

    private static String sessao(long id, String tipo, String engajamento, String contadores) {
        return """
                INSERT INTO metrica_sessao
                    (sessao_id, versao_id, turma_id, tipo, engajamento, perguntas_turma, respostas_ia,
                     duracao_efetiva_seg, tempo_pausa_seg, iniciada_em, encerrada_em, atualizado_em)
                VALUES (%d, 20, 7, %s, %s, %s, now() - interval '30 minutes', now(), now())"""
                .formatted(id, tipo, engajamento, contadores);
    }

    private static String quiz(String valores) {
        return quiz(-1, valores);
    }

    private static String quiz(long sessaoId, String valores) {
        return "INSERT INTO metrica_quiz (sessao_id, presentes, questoes, respostas, acertos, registrado_em)"
                + " VALUES (%d, %s, now())".formatted(sessaoId, valores);
    }

    private static String sinalizacao(String situacao, String gravidade, String triadaEm) {
        return sinalizacao(-1, situacao, gravidade, triadaEm);
    }

    private static String sinalizacao(long id, String situacao, String gravidade, String triadaEm) {
        return """
                INSERT INTO metrica_sinalizacao
                    (sinalizacao_id, sessao_id, versao_id, situacao, gravidade_final, registrada_em, triada_em,
                     atualizado_em)
                VALUES (%d, 1, 20, %s, %s, now(), %s, now())""".formatted(id, situacao, gravidade, triadaEm);
    }
}
