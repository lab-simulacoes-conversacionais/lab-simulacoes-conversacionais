package br.ufg.inf.labsimulacoes.metricas.infraestrutura;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import br.ufg.inf.labsimulacoes.InfraestruturaDeTeste;
import br.ufg.inf.labsimulacoes.metricas.dominio.FiltroDasMetricas;
import br.ufg.inf.labsimulacoes.metricas.dominio.LeituraDasMetricas;
import br.ufg.inf.labsimulacoes.metricas.dominio.Periodo;
import br.ufg.inf.labsimulacoes.metricas.dominio.SessaoMedida;
import br.ufg.inf.labsimulacoes.metricas.dominio.SinalizacaoMedida;
import java.time.LocalDate;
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

    /** Uma sessão que nunca chegou a metrica_sessao, como uma em andamento. */
    private static final long NAO_MEDIDA = -9_599;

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

    // ---------------------------------------------------------------------------------------------
    // Sinalizações de sessões que ainda não chegaram às métricas
    // ---------------------------------------------------------------------------------------------

    /**
     * A sinalização de uma sessão que não está em metrica_sessao vem marcada como ainda não medida, pelo filtro de
     * versão e pelo de cenário (o cenário vem da versão dela, em metrica_versao); a de uma sessão medida, não.
     */
    @Test
    void sinalizacaoDeSessaoAindaNaoMedidaVemPeloCenarioDaVersao() {
        sinalizacao(-9_591, NAO_MEDIDA);
        sinalizacao(-9_592, -9_501L);

        FiltroDasMetricas doCenario = new FiltroDasMetricas(-9_501L, null, null, null, null);
        assertThat(leitura.sinalizacoes(doCenario, FUSO))
                .extracting(SinalizacaoMedida::sinalizacaoId, SinalizacaoMedida::sessaoAindaNaoMedida)
                .containsExactly(tuple(-9_592L, false), tuple(-9_591L, true));
        assertThat(leitura.sinalizacoes(DA_VERSAO, FUSO)).extracting(SinalizacaoMedida::sinalizacaoId)
                .containsExactly(-9_592L, -9_591L);
    }

    /** Com outro cenário, ou com um filtro que depende da sessão (período, turma), ela não vem. */
    @Test
    void sinalizacaoDeSessaoAindaNaoMedidaNaoVemComOutroFiltro() {
        sinalizacao(-9_591, NAO_MEDIDA);

        assertThat(leitura.sinalizacoes(new FiltroDasMetricas(-9_502L, null, null, null, null), FUSO)).isEmpty();
        assertThat(leitura.sinalizacoes(new FiltroDasMetricas(null, VERSAO, null, null,
                        new Periodo(LocalDate.of(2001, 6, 1), LocalDate.of(2001, 6, 30))), FUSO))
                .extracting(SinalizacaoMedida::sessaoAindaNaoMedida).doesNotContain(true);
        assertThat(leitura.sinalizacoes(new FiltroDasMetricas(null, VERSAO, -1L, null, null), FUSO))
                .extracting(SinalizacaoMedida::sessaoAindaNaoMedida).doesNotContain(true);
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

    private void sinalizacao(long id, long sessao) {
        jdbc.update("INSERT INTO metrica_sinalizacao VALUES (?, ?, ?, 'CONFIRMADA', 'GRAVE', now(), now(), now())",
                id, sessao, VERSAO);
    }
}
