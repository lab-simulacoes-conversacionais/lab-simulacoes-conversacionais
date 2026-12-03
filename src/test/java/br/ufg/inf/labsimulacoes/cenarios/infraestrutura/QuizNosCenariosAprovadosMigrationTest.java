package br.ufg.inf.labsimulacoes.cenarios.infraestrutura;

import static org.assertj.core.api.Assertions.assertThat;

import br.ufg.inf.labsimulacoes.InfraestruturaDeTeste;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.configuration.FluentConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

/**
 * RN-26: a migration da E4 dá uma versão nova em rascunho, cópia da vigente, aos cenários que já tinham
 * versão aprovada, para o autor cadastrar o quiz. Roda num esquema separado: o banco chega até a migration
 * anterior, recebe os cenários e só então recebe a da E4.
 */
@SpringBootTest
@Import(InfraestruturaDeTeste.class)
class QuizNosCenariosAprovadosMigrationTest {

    private static final String ESQUEMA = "quiz_nos_aprovados";
    private static final String ANTES_DA_MIGRATION = "20261201.1213";

    @Autowired
    private Flyway flyway;

    private Connection conexao;
    private JdbcTemplate jdbc;
    private long autora;
    private long curadora;

    @BeforeEach
    void prepararBancoAntesDaMigration() throws SQLException {
        conexao = flyway.getConfiguration().getDataSource().getConnection();
        jdbc = new JdbcTemplate(new SingleConnectionDataSource(conexao, true));
        jdbc.execute("DROP SCHEMA IF EXISTS " + ESQUEMA + " CASCADE");
        flywayNoEsquema().target(ANTES_DA_MIGRATION).load().migrate();
        jdbc.execute("SET search_path TO " + ESQUEMA);
        autora = usuario("autora@escola.test");
        curadora = usuario("curadora@escola.test");
        jdbc.update("""
                INSERT INTO habilidade_bncc (codigo, descricao, etapa, ano, componente)
                VALUES ('EF08HI03', 'Descrição', 'EF', '8', 'História'),
                       ('EF08HI01', 'Descrição', 'EF', '8', 'História')""");
    }

    @AfterEach
    void fecharConexao() throws SQLException {
        jdbc.execute("RESET search_path");
        conexao.close();
    }

    @Test
    void aprovadoGanhaVersaoNovaEmRascunhoCopiadaDaVigente() {
        long cenario = cenario("APROVADO");
        long vigente = versaoAprovada(cenario, 1, "O voo do 14-bis");
        vigente(cenario, vigente);

        migrar();

        Map<String, Object> nova = versao(cenario, 2);
        assertThat(nova)
                .containsEntry("status", "RASCUNHO")
                .containsEntry("titulo", "O voo do 14-bis")
                .containsEntry("componente", "História")
                .containsEntry("etapa", "EF")
                .containsEntry("ano", "8")
                .containsEntry("faixa_etaria", "13 a 14 anos")
                .containsEntry("duracao_prevista_min", 20)
                .containsEntry("criado_por_id", autora)
                .containsEntry("aprovado_por_id", null);
        assertThat(jdbc.queryForObject(
                "SELECT conteudo ->> 'personagem' FROM cenario_versao WHERE id = ?", String.class, nova.get("id")))
                .isEqualTo("Santos Dumont");
        assertThat(habilidades((Long) nova.get("id"))).containsExactly("EF08HI01", "EF08HI03");
        // A vigente continua valendo em sala até a versão nova ser aprovada (RN-08).
        assertThat(jdbc.queryForMap("SELECT status, versao_vigente_id FROM cenario WHERE id = ?", cenario))
                .containsEntry("status", "APROVADO")
                .containsEntry("versao_vigente_id", vigente);
    }

    @Test
    void suspensoTambemGanhaVersaoNova() {
        long cenario = cenario("SUSPENSO");
        vigente(cenario, versaoAprovada(cenario, 1, "O voo do 14-bis"));

        migrar();

        assertThat(versao(cenario, 2)).containsEntry("status", "RASCUNHO");
        assertThat(jdbc.queryForObject("SELECT status FROM cenario WHERE id = ?", String.class, cenario))
                .isEqualTo("SUSPENSO");
    }

    @Test
    void copiaAVigenteQuandoHaMaisDeUmaVersaoAprovada() {
        long cenario = cenario("APROVADO");
        versaoAprovada(cenario, 1, "Primeira");
        vigente(cenario, versaoAprovada(cenario, 2, "Segunda"));

        migrar();

        assertThat(versao(cenario, 3))
                .containsEntry("status", "RASCUNHO")
                .containsEntry("titulo", "Segunda");
    }

    /** O quiz entra na versão que já está a caminho, porque o envio e a aprovação o exigem. */
    @Test
    void cenarioComVersaoNovaEmCursoNaoGanhaOutra() {
        long emRascunho = cenario("APROVADO");
        vigente(emRascunho, versaoAprovada(emRascunho, 1, "Com rascunho"));
        versaoNova(emRascunho, 2, "RASCUNHO");
        long emCuradoria = cenario("APROVADO");
        vigente(emCuradoria, versaoAprovada(emCuradoria, 1, "Com versão em curadoria"));
        versaoNova(emCuradoria, 2, "EM_CURADORIA");

        migrar();

        assertThat(numeroDeVersoes(emRascunho)).isEqualTo(2);
        assertThat(numeroDeVersoes(emCuradoria)).isEqualTo(2);
    }

    @Test
    void semVersaoVigenteOuArquivadoNaoGanhaVersao() {
        long arquivado = cenario("ARQUIVADO");
        vigente(arquivado, versaoAprovada(arquivado, 1, "Arquivado"));
        long rascunho = cenario("RASCUNHO");
        versaoNova(rascunho, 1, "RASCUNHO");
        long emCuradoria = cenario("EM_CURADORIA");
        versaoNova(emCuradoria, 1, "EM_CURADORIA");

        migrar();

        assertThat(numeroDeVersoes(arquivado)).isEqualTo(1);
        assertThat(numeroDeVersoes(rascunho)).isEqualTo(1);
        assertThat(numeroDeVersoes(emCuradoria)).isEqualTo(1);
    }

    private void migrar() {
        flywayNoEsquema().load().migrate();
    }

    private FluentConfiguration flywayNoEsquema() {
        return Flyway.configure()
                .configuration(flyway.getConfiguration())
                .schemas(ESQUEMA)
                .defaultSchema(ESQUEMA);
    }

    private long usuario(String email) {
        return jdbc.queryForObject(
                "INSERT INTO usuario (nome, email, senha_hash) VALUES ('Pessoa', ?, 'hash') RETURNING id",
                Long.class, email);
    }

    private long cenario(String status) {
        return jdbc.queryForObject(
                "INSERT INTO cenario (autor_id, status) VALUES (?, ?) RETURNING id", Long.class, autora, status);
    }

    private long versaoAprovada(long cenario, int numero, String titulo) {
        long versao = jdbc.queryForObject("""
                INSERT INTO cenario_versao (cenario_id, numero, status, titulo, conteudo, componente, etapa, ano,
                                            faixa_etaria, duracao_prevista_min, criado_por_id, aprovado_por_id,
                                            aprovado_em)
                VALUES (?, ?, 'APROVADA', ?, '{"personagem": "Santos Dumont"}', 'História', 'EF', '8',
                        '13 a 14 anos', 20, ?, ?, now())
                RETURNING id""",
                Long.class, cenario, numero, titulo, autora, curadora);
        jdbc.update("""
                INSERT INTO versao_habilidade (cenario_versao_id, habilidade_codigo)
                VALUES (?, 'EF08HI03'), (?, 'EF08HI01')""", versao, versao);
        return versao;
    }

    private void versaoNova(long cenario, int numero, String status) {
        jdbc.update("""
                INSERT INTO cenario_versao (cenario_id, numero, status, titulo, conteudo, criado_por_id)
                VALUES (?, ?, ?, 'Versão nova', '{}', ?)""",
                cenario, numero, status, autora);
    }

    private void vigente(long cenario, long versao) {
        jdbc.update("UPDATE cenario SET versao_vigente_id = ? WHERE id = ?", versao, cenario);
    }

    private Map<String, Object> versao(long cenario, int numero) {
        return jdbc.queryForMap("SELECT * FROM cenario_versao WHERE cenario_id = ? AND numero = ?", cenario, numero);
    }

    private int numeroDeVersoes(long cenario) {
        return jdbc.queryForObject("SELECT count(*) FROM cenario_versao WHERE cenario_id = ?", Integer.class, cenario);
    }

    private List<String> habilidades(long versao) {
        return jdbc.queryForList(
                "SELECT habilidade_codigo FROM versao_habilidade WHERE cenario_versao_id = ? ORDER BY 1",
                String.class, versao);
    }
}
