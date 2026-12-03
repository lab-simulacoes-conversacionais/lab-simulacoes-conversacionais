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
import java.util.List;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Lê as tabelas metrica_*: uma linha por sessão, com o quiz e o cenário da versão, e as sinalizações das mesmas
 * sessões. Nenhuma conta é feita aqui, só os filtros; os indicadores são calculados pelo domínio. Nenhuma coluna nem
 * filtro de pessoa (RN-31).
 *
 * <p>O SQL é fixo: cada filtro opcional é um parâmetro que aceita nulo ({@code CAST(:x AS ...) IS NULL OR ...}), e
 * nada do texto da consulta depende do filtro.
 */
@Repository
class LeituraDasMetricasJdbc implements LeituraDasMetricas {

    /**
     * As sessões do filtro; o período é o intervalo [inicio, fim) do encerramento, no fuso da escola. O limite nulo
     * vale como sem limite (no PostgreSQL, {@code LIMIT NULL} é o mesmo que {@code LIMIT ALL}).
     */
    private static final String SESSOES = """
            SELECT s.sessao_id, s.versao_id, v.cenario_id, s.turma_id, s.tipo, s.engajamento, s.perguntas_turma,
                   s.respostas_ia, s.duracao_efetiva_seg, s.tempo_pausa_seg, s.encerrada_em,
                   q.presentes, q.questoes, q.respostas, q.acertos
            FROM metrica_sessao s
            LEFT JOIN metrica_versao v ON v.versao_id = s.versao_id
            LEFT JOIN metrica_quiz q ON q.sessao_id = s.sessao_id
            WHERE (CAST(:cenario AS BIGINT) IS NULL OR v.cenario_id = :cenario)
              AND (CAST(:versao AS BIGINT) IS NULL OR s.versao_id = :versao)
              AND (CAST(:turma AS BIGINT) IS NULL OR s.turma_id = :turma)
              AND (CAST(:sessao AS BIGINT) IS NULL OR s.sessao_id = :sessao)
              AND (CAST(:inicio AS TIMESTAMPTZ) IS NULL OR s.encerrada_em >= :inicio)
              AND (CAST(:fim AS TIMESTAMPTZ) IS NULL OR s.encerrada_em < :fim)
            ORDER BY s.sessao_id
            LIMIT CAST(:limite AS INTEGER)""";

    /**
     * As sinalizações das sessões do filtro, com os mesmos filtros das sessões, e, se o filtro aceitar
     * ({@code :semSessao}), as que não têm sessão nas métricas, da versão ou do cenário do filtro: as que perderam a
     * sessão e as de sessões que ainda não chegaram a {@code metrica_sessao}, marcadas em
     * {@code sessao_ainda_nao_medida}.
     */
    private static final String SINALIZACOES = """
            SELECT si.sinalizacao_id, si.sessao_id, si.versao_id, si.situacao, si.gravidade_final,
                   (si.sessao_id IS NOT NULL
                    AND NOT EXISTS (SELECT 1 FROM metrica_sessao ms WHERE ms.sessao_id = si.sessao_id))
                       AS sessao_ainda_nao_medida
            FROM metrica_sinalizacao si
            WHERE si.sessao_id IN (
                      SELECT s.sessao_id
                      FROM metrica_sessao s
                      LEFT JOIN metrica_versao v ON v.versao_id = s.versao_id
                      WHERE (CAST(:cenario AS BIGINT) IS NULL OR v.cenario_id = :cenario)
                        AND (CAST(:versao AS BIGINT) IS NULL OR s.versao_id = :versao)
                        AND (CAST(:turma AS BIGINT) IS NULL OR s.turma_id = :turma)
                        AND (CAST(:sessao AS BIGINT) IS NULL OR s.sessao_id = :sessao)
                        AND (CAST(:inicio AS TIMESTAMPTZ) IS NULL OR s.encerrada_em >= :inicio)
                        AND (CAST(:fim AS TIMESTAMPTZ) IS NULL OR s.encerrada_em < :fim))
               OR (CAST(:semSessao AS BOOLEAN)
                   AND (si.sessao_id IS NULL
                        OR NOT EXISTS (SELECT 1 FROM metrica_sessao ms WHERE ms.sessao_id = si.sessao_id))
                   AND (CAST(:versao AS BIGINT) IS NULL OR si.versao_id = :versao)
                   AND (CAST(:cenario AS BIGINT) IS NULL
                        OR EXISTS (SELECT 1 FROM metrica_versao vs
                                   WHERE vs.versao_id = si.versao_id AND vs.cenario_id = :cenario)))
            ORDER BY si.sinalizacao_id""";

    private final NamedParameterJdbcTemplate jdbc;

    LeituraDasMetricasJdbc(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<SessaoMedida> sessoes(FiltroDasMetricas filtro, ZoneId fuso) {
        return jdbc.query(SESSOES, parametros(filtro, fuso).addValue("limite", null), LeituraDasMetricasJdbc::paraSessao);
    }

    @Override
    public List<SessaoMedida> sessoes(FiltroDasMetricas filtro, ZoneId fuso, int maximo) {
        if (maximo < 1) {
            throw new IllegalArgumentException("O máximo de sessões é de 1 em diante, e veio " + maximo);
        }
        return jdbc.query(
                SESSOES, parametros(filtro, fuso).addValue("limite", maximo), LeituraDasMetricasJdbc::paraSessao);
    }

    @Override
    public List<SinalizacaoMedida> sinalizacoes(FiltroDasMetricas filtro, ZoneId fuso) {
        return jdbc.query(
                SINALIZACOES,
                parametros(filtro, fuso).addValue("semSessao", filtro.aceitaSinalizacaoSemSessao()),
                LeituraDasMetricasJdbc::paraSinalizacao);
    }

    /** Os filtros como parâmetros; o que não foi filtrado vai nulo, e a condição dele vale para todas as linhas. */
    private static MapSqlParameterSource parametros(FiltroDasMetricas filtro, ZoneId fuso) {
        OffsetDateTime inicio = null;
        OffsetDateTime fim = null;
        if (filtro.periodo() != null) {
            inicio = filtro.periodo().inicioEm(fuso).atOffset(ZoneOffset.UTC);
            fim = filtro.periodo().fimExclusivoEm(fuso).atOffset(ZoneOffset.UTC);
        }
        return new MapSqlParameterSource()
                .addValue("cenario", filtro.cenarioId())
                .addValue("versao", filtro.versaoId())
                .addValue("turma", filtro.turmaId())
                .addValue("sessao", filtro.sessaoId())
                .addValue("inicio", inicio)
                .addValue("fim", fim);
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
                gravidade == null ? null : Gravidade.valueOf(gravidade),
                linha.getBoolean("sessao_ainda_nao_medida"));
    }
}
