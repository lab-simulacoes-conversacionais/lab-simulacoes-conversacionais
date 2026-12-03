package br.ufg.inf.labsimulacoes.metricas.infraestrutura;

import br.ufg.inf.labsimulacoes.metricas.dominio.ContadoresDaSessao;
import br.ufg.inf.labsimulacoes.metricas.dominio.FiltroDasMetricas;
import br.ufg.inf.labsimulacoes.metricas.dominio.LeituraDasMetricas;
import br.ufg.inf.labsimulacoes.metricas.dominio.QuizDaSessao;
import br.ufg.inf.labsimulacoes.metricas.dominio.SessaoMedida;
import br.ufg.inf.labsimulacoes.metricas.dominio.SinalizacaoMedida;
import br.ufg.inf.labsimulacoes.metricas.dominio.SinalizacaoMedida.Gravidade;
import br.ufg.inf.labsimulacoes.metricas.dominio.SinalizacaoMedida.Situacao;
import br.ufg.inf.labsimulacoes.metricas.dominio.TipoDaSessao;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Lê as tabelas metrica_*: uma linha por sessão, com o quiz e o cenário da versão, e as sinalizações das mesmas
 * sessões. Nenhuma conta é feita aqui, só os filtros; os indicadores são calculados pelo domínio. Nenhuma coluna nem
 * filtro de pessoa (RN-31).
 */
@Repository
class LeituraDasMetricasJdbc implements LeituraDasMetricas {

    private static final String SESSOES = """
            SELECT s.sessao_id, s.versao_id, v.cenario_id, s.turma_id, s.tipo, s.engajamento, s.perguntas_turma,
                   s.respostas_ia, s.duracao_efetiva_seg, s.tempo_pausa_seg, s.encerrada_em,
                   q.presentes, q.questoes, q.respostas, q.acertos
            FROM metrica_sessao s
            LEFT JOIN metrica_versao v ON v.versao_id = s.versao_id
            LEFT JOIN metrica_quiz q ON q.sessao_id = s.sessao_id
            WHERE true""";

    private static final String SINALIZACOES = """
            SELECT si.sinalizacao_id, si.sessao_id, si.versao_id, si.situacao, si.gravidade_final
            FROM metrica_sinalizacao si
            WHERE si.sessao_id IN (
                SELECT s.sessao_id FROM metrica_sessao s LEFT JOIN metrica_versao v ON v.versao_id = s.versao_id
                WHERE true%s)""";

    private static final String SEM_SESSAO = """
            OR (si.sessao_id IS NULL
                AND (CAST(? AS BIGINT) IS NULL OR si.versao_id = ?)
                AND (CAST(? AS BIGINT) IS NULL
                     OR EXISTS (SELECT 1 FROM metrica_versao vs WHERE vs.versao_id = si.versao_id AND vs.cenario_id = ?)))""";

    private final JdbcTemplate jdbc;

    LeituraDasMetricasJdbc(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<SessaoMedida> sessoes(FiltroDasMetricas filtro, ZoneId fuso) {
        List<Object> parametros = new ArrayList<>();
        String onde = condicoes(filtro, fuso, parametros);
        return jdbc.query(SESSOES + onde + " ORDER BY s.sessao_id", LeituraDasMetricasJdbc::paraSessao,
                parametros.toArray());
    }

    @Override
    public List<SinalizacaoMedida> sinalizacoes(FiltroDasMetricas filtro, ZoneId fuso) {
        List<Object> parametros = new ArrayList<>();
        String sql = SINALIZACOES.formatted(condicoes(filtro, fuso, parametros));
        if (filtro.aceitaSinalizacaoSemSessao()) {
            sql += "\n" + SEM_SESSAO;
            parametros.add(filtro.versaoId());
            parametros.add(filtro.versaoId());
            parametros.add(filtro.cenarioId());
            parametros.add(filtro.cenarioId());
        }
        return jdbc.query(sql + "\nORDER BY si.sinalizacao_id", LeituraDasMetricasJdbc::paraSinalizacao,
                parametros.toArray());
    }

    /** As condições do filtro sobre metrica_sessao (s) e metrica_versao (v), com os parâmetros na ordem. */
    private static String condicoes(FiltroDasMetricas filtro, ZoneId fuso, List<Object> parametros) {
        StringBuilder onde = new StringBuilder();
        if (filtro.cenarioId() != null) {
            onde.append(" AND v.cenario_id = ?");
            parametros.add(filtro.cenarioId());
        }
        if (filtro.versaoId() != null) {
            onde.append(" AND s.versao_id = ?");
            parametros.add(filtro.versaoId());
        }
        if (filtro.turmaId() != null) {
            onde.append(" AND s.turma_id = ?");
            parametros.add(filtro.turmaId());
        }
        if (filtro.sessaoId() != null) {
            onde.append(" AND s.sessao_id = ?");
            parametros.add(filtro.sessaoId());
        }
        if (filtro.periodo() != null) {
            onde.append(" AND s.encerrada_em >= ? AND s.encerrada_em < ?");
            parametros.add(filtro.periodo().inicioEm(fuso).atOffset(ZoneOffset.UTC));
            parametros.add(filtro.periodo().fimExclusivoEm(fuso).atOffset(ZoneOffset.UTC));
        }
        return onde.toString();
    }

    private static SessaoMedida paraSessao(ResultSet linha, int numero) throws SQLException {
        Long cenarioId = linha.getObject("cenario_id", Long.class);
        Integer perguntas = linha.getObject("perguntas_turma", Integer.class);
        Integer presentes = linha.getObject("presentes", Integer.class);
        return new SessaoMedida(
                linha.getLong("sessao_id"),
                linha.getLong("versao_id"),
                cenarioId == null ? SessaoMedida.CENARIO_DESCONHECIDO : cenarioId,
                linha.getLong("turma_id"),
                TipoDaSessao.valueOf(linha.getString("tipo")),
                linha.getObject("engajamento", Integer.class),
                perguntas == null
                        ? null
                        : new ContadoresDaSessao(
                                perguntas,
                                linha.getInt("respostas_ia"),
                                linha.getInt("duracao_efetiva_seg"),
                                linha.getInt("tempo_pausa_seg")),
                presentes == null
                        ? null
                        : new QuizDaSessao(
                                presentes, linha.getInt("questoes"), linha.getInt("respostas"), linha.getInt("acertos")),
                linha.getObject("encerrada_em", OffsetDateTime.class).toInstant());
    }

    private static SinalizacaoMedida paraSinalizacao(ResultSet linha, int numero) throws SQLException {
        String gravidade = linha.getString("gravidade_final");
        return new SinalizacaoMedida(
                linha.getLong("sinalizacao_id"),
                linha.getObject("sessao_id", Long.class),
                linha.getLong("versao_id"),
                Situacao.valueOf(linha.getString("situacao")),
                gravidade == null ? null : Gravidade.valueOf(gravidade));
    }
}
