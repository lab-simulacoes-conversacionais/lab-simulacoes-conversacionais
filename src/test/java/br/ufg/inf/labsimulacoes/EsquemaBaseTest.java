package br.ufg.inf.labsimulacoes;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

/** Regras que o próprio banco garante (Stack, seção 6). Cada teste desfaz o que gravou. */
@SpringBootTest
@Import(InfraestruturaDeTeste.class)
@Transactional
class EsquemaBaseTest {

    @Autowired
    private JdbcTemplate jdbc;

    private long usuario;
    private long turma;
    private long versao;

    @BeforeEach
    void criarDadosBase() {
        usuario = inserirUsuario("professora@escola.test");
        turma = inserirTurma("8º A");
        long cenario = id("INSERT INTO cenario (autor_id) VALUES (?) RETURNING id", usuario);
        versao = inserirVersao(cenario, 1);
    }

    @Test
    void migrationCriaAsTabelasDaEntregaUm() {
        var tabelas = jdbc.queryForList(
                "SELECT table_name FROM information_schema.tables WHERE table_schema = 'public'", String.class);

        assertThat(tabelas).contains(
                "usuario", "usuario_perfil", "turma", "parametro", "habilidade_bncc", "cenario",
                "cenario_versao", "versao_habilidade", "devolucao", "sessao", "evento_sessao", "mensagem",
                "resposta_ia_meta", "log_auditoria");
    }

    @Test
    void emailEUnicoSemDiferenciarMaiusculas() {
        assertThatThrownBy(() -> inserirUsuario("PROFESSORA@escola.test")).isInstanceOf(DataAccessException.class);
    }

    @Test
    void usuarioPodeAcumularPerfis() {
        jdbc.update("INSERT INTO usuario_perfil (usuario_id, perfil) VALUES (?, 'PROFESSOR')", usuario);

        assertThatCode(() -> jdbc.update(
                "INSERT INTO usuario_perfil (usuario_id, perfil) VALUES (?, 'CURADOR')", usuario))
                .doesNotThrowAnyException();
    }

    @Test
    void perfilForaDaListaEhRecusado() {
        assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO usuario_perfil (usuario_id, perfil) VALUES (?, 'ESTUDANTE')", usuario))
                .isInstanceOf(DataAccessException.class);
    }

    @Test
    void turmaNaoTemDuasSessoesEmAndamento() {
        inserirSessao(turma);

        assertThatThrownBy(() -> inserirSessao(turma)).isInstanceOf(DataAccessException.class);
    }

    @Test
    void outraTurmaPodeTerSessaoEmAndamento() {
        inserirSessao(turma);

        assertThatCode(() -> inserirSessao(inserirTurma("8º B"))).doesNotThrowAnyException();
    }

    @Test
    void sessaoEncerradaLiberaATurma() {
        long sessao = inserirSessao(turma);
        jdbc.update("UPDATE sessao SET status = 'ENCERRADA', encerrada_em = now() WHERE id = ?", sessao);

        assertThatCode(() -> inserirSessao(turma)).doesNotThrowAnyException();
    }

    @Test
    void pausaExigeMotivo() {
        long sessao = inserirSessao(turma);

        assertThatThrownBy(() -> jdbc.update("UPDATE sessao SET status = 'PAUSADA' WHERE id = ?", sessao))
                .isInstanceOf(DataAccessException.class);
    }

    /**
     * RN-28: de 1 a 5. A sessão é encerrada para a recusa vir da faixa, e não da regra de só a encerrada ter
     * engajamento. Cada valor roda numa execução própria, porque o primeiro comando recusado aborta a transação.
     */
    @ParameterizedTest
    @ValueSource(ints = {0, 6})
    void engajamentoVaiDeUmACinco(int engajamento) {
        assertThatThrownBy(() -> inserirSessao("ENCERRADA", null, true, engajamento))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("sessao_engajamento_check");
    }

    /** RF-29, RN-28: a participação da turma é registrada no encerramento; a sessão aberta não a tem. */
    @Test
    void sessaoEmAndamentoNaoTemEngajamento() {
        assertThatThrownBy(() -> inserirSessao("EM_ANDAMENTO", null, false, 3))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("ck_sessao_engajamento_so_encerrada");
    }

    @Test
    void sessaoPausadaNaoTemEngajamento() {
        assertThatThrownBy(() -> inserirSessao("PAUSADA", "MANUAL", false, 3))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("ck_sessao_engajamento_so_encerrada");
    }

    /** A sessão aberta também não ganha engajamento depois, por UPDATE. */
    @Test
    void engajamentoNaoEntraNaSessaoAbertaPorAtualizacao() {
        long sessao = inserirSessao(turma);

        assertThatThrownBy(() -> jdbc.update("UPDATE sessao SET engajamento = 3 WHERE id = ?", sessao))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("ck_sessao_engajamento_so_encerrada");
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 3, 5})
    void sessaoEncerradaAceitaEngajamento(int engajamento) {
        long sessao = inserirSessao("ENCERRADA", null, true, engajamento);

        assertThat(jdbc.queryForObject("SELECT engajamento FROM sessao WHERE id = ?", Integer.class, sessao))
                .isEqualTo(engajamento);
    }

    /** RN-28: a nota é opcional; a sessão encerrada sem ela é gravada e fica fora das métricas. */
    @Test
    void sessaoEncerradaSemEngajamentoEAceita() {
        long sessao = inserirSessao("ENCERRADA", null, true, null);

        assertThat(jdbc.queryForObject("SELECT engajamento FROM sessao WHERE id = ?", Integer.class, sessao))
                .isNull();
    }

    @Test
    void duracaoPrevistaFicaEntreDezETrintaMinutos() {
        assertThatThrownBy(() -> jdbc.update(
                "UPDATE cenario_versao SET duracao_prevista_min = 31 WHERE id = ?", versao))
                .isInstanceOf(DataAccessException.class);
    }

    @Test
    void versaoNaoAprovadaPodeSerEditada() {
        assertThatCode(() -> jdbc.update("UPDATE cenario_versao SET titulo = 'Novo' WHERE id = ?", versao))
                .doesNotThrowAnyException();
    }

    @Test
    void versaoAprovadaNaoPodeSerAlterada() {
        aprovarVersao();

        assertThatThrownBy(() -> jdbc.update("UPDATE cenario_versao SET titulo = 'Novo' WHERE id = ?", versao))
                .isInstanceOf(DataAccessException.class)
                .hasMessageContaining("RN-08");
    }

    @Test
    void versaoAprovadaNaoPodeSerApagada() {
        aprovarVersao();

        assertThatThrownBy(() -> jdbc.update("DELETE FROM cenario_versao WHERE id = ?", versao))
                .isInstanceOf(DataAccessException.class)
                .hasMessageContaining("RN-08");
    }

    @Test
    void devolucaoExigeComentario() {
        assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO devolucao (cenario_versao_id, curador_id, comentario) VALUES (?, ?, '   ')",
                versao, usuario))
                .isInstanceOf(DataAccessException.class);
    }

    @Test
    void mensagemDaTurmaNaoTemMetadadosDeIa() {
        long sessao = inserirSessao(turma);
        long meta = id("""
                INSERT INTO resposta_ia_meta (provedor, modelo, versao_prompt)
                VALUES ('openai', 'modelo', 'v1') RETURNING id""");

        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO mensagem (sessao_id, autoria, texto, resposta_ia_meta_id)
                VALUES (?, 'TURMA', 'Pergunta', ?)""", sessao, meta))
                .isInstanceOf(DataAccessException.class);
    }

    @Test
    void metadadosSobrevivemAExclusaoDaMensagem() {
        long sessao = inserirSessao(turma);
        long meta = id("""
                INSERT INTO resposta_ia_meta (provedor, modelo, versao_prompt)
                VALUES ('openai', 'modelo', 'v1') RETURNING id""");
        jdbc.update("""
                INSERT INTO mensagem (sessao_id, autoria, texto, resposta_ia_meta_id)
                VALUES (?, 'IA', 'Resposta', ?)""", sessao, meta);

        jdbc.update("DELETE FROM mensagem WHERE sessao_id = ?", sessao);

        assertThat(jdbc.queryForObject("SELECT count(*) FROM resposta_ia_meta WHERE id = ?", Long.class, meta))
                .isEqualTo(1);
    }

    @Test
    void logDeAuditoriaNaoPodeSerAlterado() {
        long log = inserirLog();

        assertThatThrownBy(() -> jdbc.update("UPDATE log_auditoria SET acao = 'OUTRA' WHERE id = ?", log))
                .isInstanceOf(DataAccessException.class)
                .hasMessageContaining("RN-35");
    }

    @Test
    void logDeAuditoriaNaoPodeSerApagado() {
        long log = inserirLog();

        assertThatThrownBy(() -> jdbc.update("DELETE FROM log_auditoria WHERE id = ?", log))
                .isInstanceOf(DataAccessException.class)
                .hasMessageContaining("RN-35");
    }

    @Test
    void logDeAuditoriaNaoPodeSerEsvaziado() {
        assertThatThrownBy(() -> jdbc.execute("TRUNCATE log_auditoria"))
                .isInstanceOf(DataAccessException.class)
                .hasMessageContaining("RN-35");
    }

    private long inserirUsuario(String email) {
        return id("INSERT INTO usuario (nome, email, senha_hash) VALUES ('Nome', ?, 'hash') RETURNING id", email);
    }

    private long inserirTurma(String rotulo) {
        return id("""
                INSERT INTO turma (escola, ano_serie, turno, rotulo)
                VALUES ('Escola', '8º ano', 'Manhã', ?) RETURNING id""", rotulo);
    }

    private long inserirVersao(long cenario, int numero) {
        return id("""
                INSERT INTO cenario_versao (cenario_id, numero, titulo, conteudo, criado_por_id)
                VALUES (?, ?, 'Título', '{}', ?) RETURNING id""", cenario, numero, usuario);
    }

    private long inserirSessao(long idTurma) {
        return id("""
                INSERT INTO sessao (professor_id, turma_id, cenario_versao_id)
                VALUES (?, ?, ?) RETURNING id""", usuario, idTurma, versao);
    }

    /** Uma sessão já no status dado, na turma dos dados base, com ou sem engajamento. */
    private long inserirSessao(String status, String motivoDaPausa, boolean encerrada, Integer engajamento) {
        return id("""
                INSERT INTO sessao (professor_id, turma_id, cenario_versao_id, status, motivo_pausa, encerrada_em,
                                    engajamento)
                VALUES (?, ?, ?, ?, ?, CASE WHEN ? THEN now() END, ?) RETURNING id""",
                usuario, turma, versao, status, motivoDaPausa, encerrada, engajamento);
    }

    private long inserirLog() {
        return id("""
                INSERT INTO log_auditoria (usuario_id, acao, entidade)
                VALUES (?, 'APROVAR', 'cenario') RETURNING id""", usuario);
    }

    private void aprovarVersao() {
        jdbc.update("""
                UPDATE cenario_versao SET status = 'APROVADA', aprovado_por_id = ?, aprovado_em = now()
                WHERE id = ?""", usuario, versao);
    }

    private long id(String sql, Object... argumentos) {
        return jdbc.queryForObject(sql, Long.class, argumentos);
    }
}
