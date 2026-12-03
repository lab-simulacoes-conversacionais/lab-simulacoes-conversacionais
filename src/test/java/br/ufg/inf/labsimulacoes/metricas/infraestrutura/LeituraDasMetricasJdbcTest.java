package br.ufg.inf.labsimulacoes.metricas.infraestrutura;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import br.ufg.inf.labsimulacoes.InfraestruturaDeTeste;
import br.ufg.inf.labsimulacoes.metricas.dominio.FiltroDasMetricas;
import br.ufg.inf.labsimulacoes.metricas.dominio.LeituraDasMetricas;
import br.ufg.inf.labsimulacoes.metricas.dominio.SessaoMedida;
import java.time.ZoneId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.InvalidDataAccessApiUsageException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

/**
 * O limite de linhas da leitura das sessões fica no SQL ({@code LIMIT}), em ordem de sessão; sem limite, vêm todas.
 * Três sessões de uma versão só deste teste, com ids negativos, desfeitas no fim de cada teste.
 */
@SpringBootTest
@Import(InfraestruturaDeTeste.class)
@Transactional
class LeituraDasMetricasJdbcTest {

    private static final ZoneId FUSO = ZoneId.of("America/Sao_Paulo");
    private static final long VERSAO = -9_501;
    private static final FiltroDasMetricas DA_VERSAO = new FiltroDasMetricas(null, VERSAO, null, null, null);

    @Autowired
    private LeituraDasMetricas leitura;

    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void gravarTresSessoes() {
        jdbc.update("INSERT INTO metrica_versao VALUES (?, -9501, now())", VERSAO);
        for (long sessao = -9_503; sessao <= -9_501; sessao++) {
            jdbc.update("""
                    INSERT INTO metrica_sessao VALUES (?, ?, -1, 'SIMULACAO', 3, 1, 1, 60, 0,
                        '2001-06-12T14:00:00Z', '2001-06-12T15:00:00Z', '2001-06-12T15:00:00Z')""", sessao, VERSAO);
        }
    }

    @Test
    void semLimiteVemTodasEmOrdemDeSessao() {
        assertThat(leitura.sessoes(DA_VERSAO, FUSO)).extracting(SessaoMedida::sessaoId)
                .containsExactly(-9_503L, -9_502L, -9_501L);
    }

    @Test
    void comLimiteVemSoAsPrimeiras() {
        assertThat(leitura.sessoes(DA_VERSAO, FUSO, 2)).extracting(SessaoMedida::sessaoId)
                .containsExactly(-9_503L, -9_502L);
        assertThat(leitura.sessoes(DA_VERSAO, FUSO, 1)).extracting(SessaoMedida::sessaoId)
                .containsExactly(-9_503L);
    }

    @Test
    void limiteAcimaDoQueHaTrazTodas() {
        assertThat(leitura.sessoes(DA_VERSAO, FUSO, 5)).hasSize(3);
    }

    /** O {@code @Repository} traduz a recusa para a exceção de acesso a dados do Spring, com ela como causa. */
    @ParameterizedTest
    @ValueSource(ints = {0, -1})
    void limiteMenorQueUmERecusado(int maximo) {
        assertThatThrownBy(() -> leitura.sessoes(DA_VERSAO, FUSO, maximo))
                .isInstanceOf(InvalidDataAccessApiUsageException.class)
                .hasRootCauseInstanceOf(IllegalArgumentException.class)
                .hasRootCauseMessage("O máximo de sessões é de 1 em diante, e veio " + maximo);
    }
}
