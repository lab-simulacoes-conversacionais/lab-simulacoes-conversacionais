package br.ufg.inf.labsimulacoes.metricas.aplicacao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

import br.ufg.inf.labsimulacoes.acesso.TurmasDaEscola;
import br.ufg.inf.labsimulacoes.metricas.dominio.FiltroDasMetricas;
import br.ufg.inf.labsimulacoes.metricas.dominio.LeituraDasMetricas;
import br.ufg.inf.labsimulacoes.metricas.dominio.Recorte;
import br.ufg.inf.labsimulacoes.metricas.dominio.RecorteGrandeDemais;
import br.ufg.inf.labsimulacoes.metricas.dominio.SessaoMedida;
import br.ufg.inf.labsimulacoes.metricas.dominio.SinalizacaoMedida;
import br.ufg.inf.labsimulacoes.metricas.dominio.TipoDaSessao;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.stream.LongStream;
import org.junit.jupiter.api.Test;

/** O recorte por sessão tem um limite de linhas; os outros recortes e o total não. Sem banco nem Spring. */
class LimiteDoRecortePorSessaoTest {

    private static final ZoneId FUSO = ZoneId.of("America/Sao_Paulo");

    @Test
    void recortePorSessaoAcimaDoLimitePedeUmFiltroMaisEstreito() {
        var consulta = consultaCom(ConsultaDasMetricas.LIMITE_DO_RECORTE_POR_SESSAO + 1);

        assertThatThrownBy(() -> consulta.porRecorte(Recorte.SESSAO, FiltroDasMetricas.nenhum()))
                .isInstanceOfSatisfying(RecorteGrandeDemais.class, erro -> {
                    assertThat(erro.sessoes()).isEqualTo(501);
                    assertThat(erro.limite()).isEqualTo(500);
                })
                .hasMessageContaining("Escolha um período menor");
    }

    @Test
    void noLimiteEOsOutrosRecortesPassam() {
        assertThat(consultaCom(ConsultaDasMetricas.LIMITE_DO_RECORTE_POR_SESSAO)
                        .porRecorte(Recorte.SESSAO, FiltroDasMetricas.nenhum()))
                .hasSize(500);
        var grande = consultaCom(ConsultaDasMetricas.LIMITE_DO_RECORTE_POR_SESSAO + 1);
        assertThat(grande.porRecorte(Recorte.TURMA, FiltroDasMetricas.nenhum())).hasSize(1);
        assertThat(grande.total(FiltroDasMetricas.nenhum()).simulacao().engajamento().sessoes()).isEqualTo(501);
    }

    private static ConsultaDasMetricas consultaCom(int sessoes) {
        List<SessaoMedida> medidas = LongStream.rangeClosed(1, sessoes)
                .mapToObj(id -> new SessaoMedida(
                        id, 20, 200, 7, TipoDaSessao.SIMULACAO, 3, null, null, Instant.parse("2026-11-30T15:00:00Z")))
                .toList();
        LeituraDasMetricas leitura = new LeituraDasMetricas() {
            @Override
            public List<SessaoMedida> sessoes(FiltroDasMetricas filtro, ZoneId fuso) {
                return medidas;
            }

            @Override
            public List<SinalizacaoMedida> sinalizacoes(FiltroDasMetricas filtro, ZoneId fuso) {
                return List.of();
            }
        };
        return new ConsultaDasMetricas(leitura, mock(TurmasDaEscola.class), FUSO);
    }
}
