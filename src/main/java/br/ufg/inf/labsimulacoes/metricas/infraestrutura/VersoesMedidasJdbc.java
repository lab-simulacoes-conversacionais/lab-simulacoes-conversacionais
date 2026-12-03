package br.ufg.inf.labsimulacoes.metricas.infraestrutura;

import br.ufg.inf.labsimulacoes.metricas.dominio.VersaoDoCenarioMedida;
import br.ufg.inf.labsimulacoes.metricas.dominio.VersoesMedidas;
import java.time.ZoneOffset;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Tabela metrica_versao, com a versão como chave. A versão aprovada não muda de cenário (RN-08): a reentrega, com o
 * mesmo cenário, não muda a linha, nem a data. O atualizado_em é o momento da aprovação.
 */
@Repository
class VersoesMedidasJdbc implements VersoesMedidas {

    private static final String LIGAR = """
            INSERT INTO metrica_versao AS m (versao_id, cenario_id, atualizado_em)
            VALUES (?, ?, ?)
            ON CONFLICT (versao_id) DO UPDATE SET
                cenario_id    = EXCLUDED.cenario_id,
                atualizado_em = GREATEST(m.atualizado_em, EXCLUDED.atualizado_em)
            WHERE m.cenario_id IS DISTINCT FROM EXCLUDED.cenario_id""";

    private final JdbcTemplate jdbc;

    VersoesMedidasJdbc(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public boolean ligar(VersaoDoCenarioMedida versao) {
        return jdbc.update(
                        LIGAR, versao.versaoId(), versao.cenarioId(), versao.aprovadaEm().atOffset(ZoneOffset.UTC))
                == 1;
    }
}
