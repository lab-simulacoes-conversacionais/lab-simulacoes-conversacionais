package br.ufg.inf.labsimulacoes.metricas.infraestrutura;

import br.ufg.inf.labsimulacoes.metricas.dominio.RegistroDaSinalizacao;
import br.ufg.inf.labsimulacoes.metricas.dominio.SinalizacoesMedidas;
import br.ufg.inf.labsimulacoes.metricas.dominio.TriagemDaSinalizacao;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Tabela metrica_sinalizacao, com a sinalização como chave. Cada evento só escreve as suas colunas, e o banco decide
 * no próprio upsert se a linha muda, sem trava na aplicação. O atualizado_em é o momento mais novo entre o registro
 * e a triagem que a linha já recebeu.
 */
@Repository
class SinalizacoesMedidasJdbc implements SinalizacoesMedidas {

    /**
     * O registro cria a sinalização pendente ou só completa a sessão e a data do registro: a situação, a gravidade e
     * a data da triagem ficam como estão. A reentrega, com os mesmos valores, não muda a linha.
     */
    private static final String REGISTRAR = """
            INSERT INTO metrica_sinalizacao AS m
                (sinalizacao_id, sessao_id, versao_id, situacao, gravidade_final, registrada_em, triada_em,
                 atualizado_em)
            VALUES (?, ?, ?, 'PENDENTE', NULL, ?, NULL, ?)
            ON CONFLICT (sinalizacao_id) DO UPDATE SET
                sessao_id     = EXCLUDED.sessao_id,
                registrada_em = EXCLUDED.registrada_em,
                atualizado_em = GREATEST(m.atualizado_em, EXCLUDED.atualizado_em)
            WHERE m.sessao_id IS DISTINCT FROM EXCLUDED.sessao_id
               OR m.registrada_em IS DISTINCT FROM EXCLUDED.registrada_em""";

    /**
     * A triagem cria a sinalização ainda sem o registro, ou grava a decisão sobre a linha pendente. Numa linha já
     * triada, só uma triagem mais nova vale; no empate, fica a que chegou primeiro, e a reentrega não muda nada. A
     * sessão e a data do registro ficam como estão, e a linha nunca volta a pendente, porque a triagem não é.
     */
    private static final String TRIAR = """
            INSERT INTO metrica_sinalizacao AS m
                (sinalizacao_id, sessao_id, versao_id, situacao, gravidade_final, registrada_em, triada_em,
                 atualizado_em)
            VALUES (?, NULL, ?, ?, ?, NULL, ?, ?)
            ON CONFLICT (sinalizacao_id) DO UPDATE SET
                situacao        = EXCLUDED.situacao,
                gravidade_final = EXCLUDED.gravidade_final,
                triada_em       = EXCLUDED.triada_em,
                atualizado_em   = GREATEST(m.atualizado_em, EXCLUDED.atualizado_em)
            WHERE m.triada_em IS NULL OR EXCLUDED.triada_em > m.triada_em""";

    private final JdbcTemplate jdbc;

    SinalizacoesMedidasJdbc(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public boolean registrar(RegistroDaSinalizacao registro) {
        return jdbc.update(
                        REGISTRAR,
                        registro.sinalizacaoId(),
                        registro.sessaoId(),
                        registro.versaoId(),
                        utc(registro.registradaEm()),
                        utc(registro.registradaEm()))
                == 1;
    }

    @Override
    public boolean triar(TriagemDaSinalizacao triagem) {
        return jdbc.update(
                        TRIAR,
                        triagem.sinalizacaoId(),
                        triagem.versaoId(),
                        triagem.situacao().name(),
                        triagem.gravidadeFinal() == null ? null : triagem.gravidadeFinal().name(),
                        utc(triagem.triadaEm()),
                        utc(triagem.triadaEm()))
                == 1;
    }

    private static OffsetDateTime utc(Instant instante) {
        return instante.atOffset(ZoneOffset.UTC);
    }
}
