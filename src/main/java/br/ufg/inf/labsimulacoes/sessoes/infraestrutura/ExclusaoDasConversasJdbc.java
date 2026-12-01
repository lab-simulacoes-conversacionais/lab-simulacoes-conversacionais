package br.ufg.inf.labsimulacoes.sessoes.infraestrutura;

import br.ufg.inf.labsimulacoes.sessoes.dominio.ExclusaoDasConversas;
import br.ufg.inf.labsimulacoes.sessoes.dominio.ExecucaoDaRetencao;
import br.ufg.inf.labsimulacoes.sessoes.dominio.RegistroDoEncerramento;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import org.springframework.jdbc.core.JdbcTemplate;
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
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("A retenção das conversas precisa rodar numa transação");
        }
        return Boolean.TRUE.equals(
                jdbc.queryForObject("SELECT pg_try_advisory_xact_lock(?)", Boolean.class, TRAVA_DA_RETENCAO));
    }

    @Override
    public List<Long> encerradasSemContadores() {
        return jdbc.queryForList(
                "SELECT id FROM sessao WHERE status = 'ENCERRADA' AND NOT (" + COM_OS_CONTADORES + ") ORDER BY id",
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
    public int apagarMensagensDasEncerradas() {
        return jdbc.update("""
                DELETE FROM mensagem
                WHERE sessao_id IN (SELECT id FROM sessao WHERE status = 'ENCERRADA' AND (""" + COM_OS_CONTADORES + "))");
    }

    @Override
    public void registrar(ExecucaoDaRetencao execucao) {
        jdbc.update(
                """
                INSERT INTO execucao_retencao (executada_em, fim_da_poc, contadores_calculados, mensagens_apagadas)
                VALUES (?, ?, ?, ?)""",
                execucao.executadaEm().atOffset(ZoneOffset.UTC),
                execucao.fimDaPoc(),
                execucao.contadoresCalculados(),
                execucao.mensagensApagadas());
    }
}
