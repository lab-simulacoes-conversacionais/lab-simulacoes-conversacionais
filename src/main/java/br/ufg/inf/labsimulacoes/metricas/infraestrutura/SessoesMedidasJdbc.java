package br.ufg.inf.labsimulacoes.metricas.infraestrutura;

import br.ufg.inf.labsimulacoes.metricas.dominio.ContadoresDaSessao;
import br.ufg.inf.labsimulacoes.metricas.dominio.RetratoDaSessao;
import br.ufg.inf.labsimulacoes.metricas.dominio.SessoesMedidas;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Tabela metrica_sessao, com a sessão como chave. O banco decide, no próprio upsert, se o retrato que chegou vale
 * mais que o gravado, sem trava na aplicação: dois ouvintes ao mesmo tempo não regridem a linha.
 */
@Repository
class SessoesMedidasJdbc implements SessoesMedidas {

    /**
     * A regra vale só para metrica_sessao, porque os contadores de uma sessão só crescem: a resposta que chega
     * depois do encerramento soma uma, e a retenção preenche os que faltavam. No quiz, a correção pode diminuir os
     * números, e lá o registro mais novo substitui o anterior inteiro.
     *
     * <ul>
     *   <li>o retrato mais novo vale;
     *   <li>no mesmo instante, vale se nenhum contador diminuir;
     *   <li>um valor nulo do retrato nunca apaga o gravado: os quatro contadores vêm juntos, então o COALESCE de
     *       cada um guarda os quatro do mesmo lado.
     * </ul>
     */
    private static final String GRAVAR = """
            INSERT INTO metrica_sessao AS m
                (sessao_id, versao_id, turma_id, tipo, engajamento, perguntas_turma, respostas_ia,
                 duracao_efetiva_seg, tempo_pausa_seg, iniciada_em, encerrada_em, atualizado_em)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            ON CONFLICT (sessao_id) DO UPDATE SET
                versao_id           = EXCLUDED.versao_id,
                turma_id            = EXCLUDED.turma_id,
                tipo                = EXCLUDED.tipo,
                engajamento         = COALESCE(EXCLUDED.engajamento, m.engajamento),
                perguntas_turma     = COALESCE(EXCLUDED.perguntas_turma, m.perguntas_turma),
                respostas_ia        = COALESCE(EXCLUDED.respostas_ia, m.respostas_ia),
                duracao_efetiva_seg = COALESCE(EXCLUDED.duracao_efetiva_seg, m.duracao_efetiva_seg),
                tempo_pausa_seg     = COALESCE(EXCLUDED.tempo_pausa_seg, m.tempo_pausa_seg),
                iniciada_em         = EXCLUDED.iniciada_em,
                encerrada_em        = EXCLUDED.encerrada_em,
                atualizado_em       = EXCLUDED.atualizado_em
            WHERE EXCLUDED.atualizado_em > m.atualizado_em
               OR (EXCLUDED.atualizado_em = m.atualizado_em
                   AND (m.perguntas_turma IS NULL OR EXCLUDED.perguntas_turma IS NULL
                        OR EXCLUDED.perguntas_turma >= m.perguntas_turma)
                   AND (m.respostas_ia IS NULL OR EXCLUDED.respostas_ia IS NULL
                        OR EXCLUDED.respostas_ia >= m.respostas_ia)
                   AND (m.duracao_efetiva_seg IS NULL OR EXCLUDED.duracao_efetiva_seg IS NULL
                        OR EXCLUDED.duracao_efetiva_seg >= m.duracao_efetiva_seg)
                   AND (m.tempo_pausa_seg IS NULL OR EXCLUDED.tempo_pausa_seg IS NULL
                        OR EXCLUDED.tempo_pausa_seg >= m.tempo_pausa_seg))""";

    private final JdbcTemplate jdbc;

    SessoesMedidasJdbc(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public boolean gravar(RetratoDaSessao retrato) {
        ContadoresDaSessao contadores = retrato.contadores();
        return jdbc.update(
                        GRAVAR,
                        retrato.sessaoId(),
                        retrato.versaoId(),
                        retrato.turmaId(),
                        retrato.tipo().name(),
                        retrato.engajamento(),
                        contadores == null ? null : contadores.perguntasDaTurma(),
                        contadores == null ? null : contadores.respostasDaIa(),
                        contadores == null ? null : contadores.duracaoEfetivaSeg(),
                        contadores == null ? null : contadores.tempoEmPausaSeg(),
                        utc(retrato.iniciadaEm()),
                        utc(retrato.encerradaEm()),
                        utc(retrato.atualizadoEm()))
                == 1;
    }

    private static OffsetDateTime utc(Instant instante) {
        return instante.atOffset(ZoneOffset.UTC);
    }
}
