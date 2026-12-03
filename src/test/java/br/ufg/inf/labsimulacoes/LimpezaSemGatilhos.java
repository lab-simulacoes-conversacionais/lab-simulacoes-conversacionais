package br.ufg.inf.labsimulacoes;

import java.util.function.Consumer;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Só para testes que confirmam dados no banco compartilhado: apaga o que os gatilhos de imutabilidade não deixam
 * apagar, como a versão aprovada e o quiz dela (RN-08) e o log de auditoria (RN-35), para o teste não deixar nada
 * para trás e não atrapalhar os testes que rodam depois no mesmo banco.
 *
 * <p>Os comandos rodam numa transação com {@code SET LOCAL session_replication_role = replica}, que desliga os
 * gatilhos, inclusive os das chaves estrangeiras, só nessa transação: quem chama apaga também todas as linhas que
 * apontam para as que saem. Exige superusuário, como o usuário do PostgreSQL do Testcontainers; nunca é usado pela
 * aplicação.
 */
public final class LimpezaSemGatilhos {

    private LimpezaSemGatilhos() {}

    public static void apagar(JdbcTemplate jdbc, TransactionTemplate transacao, Consumer<JdbcTemplate> comandos) {
        transacao.executeWithoutResult(status -> {
            Boolean superusuario = jdbc.queryForObject(
                    "SELECT rolsuper FROM pg_roles WHERE rolname = current_user", Boolean.class);
            if (!Boolean.TRUE.equals(superusuario)) {
                throw new IllegalStateException("A limpeza sem gatilhos exige um superusuário do banco de teste");
            }
            jdbc.execute("SET LOCAL session_replication_role = replica");
            comandos.accept(jdbc);
        });
    }

    /**
     * Apaga cenários inteiros, com as versões, o quiz, as habilidades ligadas, as sinalizações guardadas por Cenários
     * e a cópia delas, sem os gatilhos. As habilidades do catálogo ficam: só a ligação com a versão sai.
     */
    public static void apagarCenarios(JdbcTemplate jdbc, Long... cenarios) {
        Object[] ids = {cenarios};
        String versoes = "SELECT id FROM cenario_versao WHERE cenario_id = ANY (?)";
        jdbc.update("DELETE FROM alternativa WHERE questao_id IN (SELECT id FROM questao WHERE cenario_versao_id IN ("
                + versoes + "))", ids);
        jdbc.update("DELETE FROM questao WHERE cenario_versao_id IN (" + versoes + ")", ids);
        jdbc.update("DELETE FROM versao_habilidade WHERE cenario_versao_id IN (" + versoes + ")", ids);
        jdbc.update("DELETE FROM checklist_curadoria WHERE cenario_versao_id IN (" + versoes + ")", ids);
        jdbc.update("DELETE FROM devolucao WHERE cenario_versao_id IN (" + versoes + ")", ids);
        jdbc.update("DELETE FROM pergunta_de_teste WHERE cenario_versao_id IN (" + versoes + ")", ids);
        jdbc.update("DELETE FROM quiz_sugerido_por_ia WHERE cenario_versao_id IN (" + versoes + ")", ids);
        jdbc.update("DELETE FROM sinalizacao_do_cenario WHERE cenario_id = ANY (?)", ids);
        jdbc.update("DELETE FROM cenario_versao WHERE cenario_id = ANY (?)", ids);
        jdbc.update("DELETE FROM cenario WHERE id = ANY (?)", ids);
    }

    /** Se a habilidade já está no catálogo, antes de o teste a criar com os dados de teste. */
    public static boolean habilidadeExiste(JdbcTemplate jdbc, String codigo) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM habilidade_bncc WHERE codigo = ?)", Boolean.class, codigo));
    }

    /**
     * Apaga a habilidade que o teste pôs no catálogo, se nada mais a usa: os testes do catálogo contam com a tabela
     * como a deixaram. Quem chama só a apaga se ela não existia antes do teste ({@link #habilidadeExiste}).
     */
    public static void apagarHabilidadeSemUso(JdbcTemplate jdbc, String codigo) {
        jdbc.update("""
                DELETE FROM habilidade_bncc h WHERE h.codigo = ?
                  AND NOT EXISTS (SELECT 1 FROM versao_habilidade v WHERE v.habilidade_codigo = h.codigo)
                  AND NOT EXISTS (SELECT 1 FROM questao q WHERE q.habilidade_codigo = h.codigo)""", codigo);
    }

    /** Apaga usuários com os perfis e as linhas do log de auditoria em nome deles, sem os gatilhos. */
    public static void apagarUsuarios(JdbcTemplate jdbc, Long... usuarios) {
        Object[] ids = {usuarios};
        jdbc.update("DELETE FROM log_auditoria WHERE usuario_id = ANY (?)", ids);
        jdbc.update("DELETE FROM usuario_perfil WHERE usuario_id = ANY (?)", ids);
        jdbc.update("DELETE FROM usuario WHERE id = ANY (?)", ids);
    }
}
