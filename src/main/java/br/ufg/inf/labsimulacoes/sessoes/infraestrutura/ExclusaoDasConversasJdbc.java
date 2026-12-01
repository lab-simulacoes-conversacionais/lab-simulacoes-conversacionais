package br.ufg.inf.labsimulacoes.sessoes.infraestrutura;

import br.ufg.inf.labsimulacoes.sessoes.dominio.ExclusaoDasConversas;
import br.ufg.inf.labsimulacoes.sessoes.dominio.ExecucaoDaRetencao;
import br.ufg.inf.labsimulacoes.sessoes.dominio.RegistroDoEncerramento;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Savepoint;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;
import javax.sql.DataSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * A retenção das conversas com SQL direto, como o resto das sessões. Só a tabela mensagem perde linhas; a
 * sinalização aponta para ela com {@code ON DELETE SET NULL} e guarda a sua cópia dos textos (RN-33).
 */
@Repository
class ExclusaoDasConversasJdbc implements ExclusaoDasConversas {

    /** Chave da trava da retenção no PostgreSQL; só ela usa este número. */
    private static final long TRAVA_DA_RETENCAO = 0x5245_5445_4E43_414FL;

    private static final String COM_OS_CONTADORES = """
            perguntas_turma IS NOT NULL AND respostas_ia IS NOT NULL
            AND duracao_efetiva_seg IS NOT NULL AND tempo_pausa_seg IS NOT NULL""";

    private final JdbcTemplate jdbc;

    ExclusaoDasConversasJdbc(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** A trava é da transação: sai sozinha no commit ou no rollback, mesmo se a aplicação cair no meio. */
    @Override
    public boolean travarExecucao() {
        exigirTransacao();
        return Boolean.TRUE.equals(
                jdbc.queryForObject("SELECT pg_try_advisory_xact_lock(?)", Boolean.class, TRAVA_DA_RETENCAO));
    }

    /**
     * O savepoint é feito direto na conexão da transação, a mesma que o JdbcTemplate usa: o JpaTransactionManager não
     * aceita transações aninhadas com o Hibernate. Nada do trabalho passa pelo JPA, então o desfeito no banco não
     * deixa entidades desatualizadas para trás.
     */
    @Override
    public <T> T isolado(Supplier<T> trabalho) {
        Objects.requireNonNull(trabalho, "trabalho");
        exigirTransacao();
        DataSource banco = Objects.requireNonNull(jdbc.getDataSource(), "dataSource");
        Connection conexao = DataSourceUtils.getConnection(banco);
        try {
            Savepoint savepoint = savepoint(conexao);
            T resultado;
            try {
                resultado = trabalho.get();
            } catch (RuntimeException | Error e) {
                desfazer(conexao, savepoint, e);
                throw e;
            }
            liberar(conexao, savepoint);
            return resultado;
        } finally {
            DataSourceUtils.releaseConnection(conexao, banco);
        }
    }

    @Override
    public List<Long> sessoesAConferir() {
        return jdbc.queryForList(
                "SELECT s.id FROM sessao s WHERE s.status <> 'ENCERRADA' OR NOT (" + COM_OS_CONTADORES
                        + ") OR EXISTS (SELECT 1 FROM mensagem m WHERE m.sessao_id = s.id) ORDER BY s.id",
                Long.class);
    }

    /** Os quatro juntos, e não só os que faltam, para não misturar contagens de momentos diferentes. */
    @Override
    public boolean completarContadores(long sessaoId, RegistroDoEncerramento registro) {
        Objects.requireNonNull(registro, "registro");
        return jdbc.update(
                        """
                        UPDATE sessao
                           SET perguntas_turma = ?, respostas_ia = ?, duracao_efetiva_seg = ?, tempo_pausa_seg = ?
                         WHERE id = ? AND status = 'ENCERRADA' AND NOT (""" + COM_OS_CONTADORES + ")",
                        registro.perguntasDaTurma(),
                        registro.respostasDaIa(),
                        registro.duracaoEfetivaSeg(),
                        registro.tempoEmPausaSeg(),
                        sessaoId)
                == 1;
    }

    @Override
    public int apagarMensagens(long sessaoId) {
        return jdbc.update(
                """
                DELETE FROM mensagem
                WHERE sessao_id = ?
                  AND EXISTS (SELECT 1 FROM sessao s WHERE s.id = mensagem.sessao_id AND s.status = 'ENCERRADA'
                              AND (""" + COM_OS_CONTADORES + "))",
                sessaoId);
    }

    @Override
    public void registrar(ExecucaoDaRetencao execucao) {
        jdbc.update(
                """
                INSERT INTO execucao_retencao (executada_em, fim_da_poc, sessoes_encerradas, contadores_calculados,
                                               mensagens_apagadas, sessoes_com_falha)
                VALUES (?, ?, ?, ?, ?, ?)""",
                execucao.executadaEm().atOffset(ZoneOffset.UTC),
                execucao.fimDaPoc(),
                execucao.sessoesEncerradas(),
                execucao.contadoresCalculados(),
                execucao.mensagensApagadas(),
                execucao.sessoesComFalha());
    }

    private static void exigirTransacao() {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("A retenção das conversas precisa rodar numa transação");
        }
    }

    private Savepoint savepoint(Connection conexao) {
        try {
            return conexao.setSavepoint();
        } catch (SQLException e) {
            throw traduzir("criar o savepoint da sessão", e);
        }
    }

    private void liberar(Connection conexao, Savepoint savepoint) {
        try {
            conexao.releaseSavepoint(savepoint);
        } catch (SQLException e) {
            throw traduzir("liberar o savepoint da sessão", e);
        }
    }

    /** Se nem o savepoint puder ser desfeito, a falha original segue, com essa junto. */
    private static void desfazer(Connection conexao, Savepoint savepoint, Throwable falha) {
        try {
            conexao.rollback(savepoint);
        } catch (SQLException e) {
            falha.addSuppressed(e);
        }
    }

    private RuntimeException traduzir(String tarefa, SQLException e) {
        RuntimeException traduzida = jdbc.getExceptionTranslator().translate(tarefa, null, e);
        return traduzida != null ? traduzida : new IllegalStateException("Não deu para " + tarefa, e);
    }
}
