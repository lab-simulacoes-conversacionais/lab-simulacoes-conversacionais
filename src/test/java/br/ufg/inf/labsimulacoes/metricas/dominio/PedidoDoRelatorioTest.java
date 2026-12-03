package br.ufg.inf.labsimulacoes.metricas.dominio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/** RF-32: o pedido de exportação, que só aceita relatórios agregados (RN-31), e os filtros que vão para o log (RN-35). */
class PedidoDoRelatorioTest {

    @Test
    void recortePorSessaoNaoCabeNoRelatorio() {
        assertThatThrownBy(() -> new PedidoDoRelatorio(FormatoDoRelatorio.CSV, FiltroDasMetricas.nenhum(), Recorte.SESSAO))
                .isInstanceOf(RecorteForaDoRelatorio.class)
                .hasMessageContaining("agregado");
    }

    @ParameterizedTest
    @EnumSource(value = Recorte.class, names = {"VERSAO", "CENARIO", "TURMA"})
    void recortesAgregadosCabemNoRelatorio(Recorte recorte) {
        var pedido = new PedidoDoRelatorio(FormatoDoRelatorio.PDF, FiltroDasMetricas.nenhum(), recorte);

        assertThat(pedido.recorteEscolhido()).contains(recorte);
    }

    @Test
    void semRecorteSaoSoOTotalEAComparacao() {
        var pedido = new PedidoDoRelatorio(FormatoDoRelatorio.CSV, FiltroDasMetricas.nenhum(), null);

        assertThat(pedido.recorteEscolhido()).isEmpty();
    }

    @Test
    void formatoEFiltroSaoObrigatorios() {
        assertThatThrownBy(() -> new PedidoDoRelatorio(null, FiltroDasMetricas.nenhum(), null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new PedidoDoRelatorio(FormatoDoRelatorio.CSV, null, null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void logRecebeSoOsFiltrosQueVieram() {
        var periodo = new Periodo(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30));
        var filtro = new FiltroDasMetricas(10L, 20L, 30L, 40L, periodo);

        assertThat(new PedidoDoRelatorio(FormatoDoRelatorio.PDF, filtro, Recorte.TURMA).filtrosParaOLog())
                .isEqualTo(Map.of(
                        "cenarioId", "10",
                        "versaoId", "20",
                        "turmaId", "30",
                        "sessaoId", "40",
                        "inicio", "2026-11-01",
                        "fim", "2026-11-30",
                        "recorte", "TURMA"));
        assertThat(new PedidoDoRelatorio(FormatoDoRelatorio.CSV, FiltroDasMetricas.nenhum(), null).filtrosParaOLog())
                .isEmpty();
    }

    @Test
    void filtrosDoLogVemSempreNaMesmaOrdem() {
        var periodo = new Periodo(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30));
        var filtro = new FiltroDasMetricas(10L, 20L, 30L, 40L, periodo);

        assertThat(new PedidoDoRelatorio(FormatoDoRelatorio.PDF, filtro, Recorte.TURMA).filtrosParaOLog().keySet())
                .containsExactly("cenarioId", "versaoId", "turmaId", "sessaoId", "inicio", "fim", "recorte");
    }

    @Test
    void filtrosDoLogNaoSeAlteram() {
        var filtro = new FiltroDasMetricas(10L, null, null, null, null);
        Map<String, String> filtros = new PedidoDoRelatorio(FormatoDoRelatorio.CSV, filtro, null).filtrosParaOLog();

        assertThatThrownBy(() -> filtros.put("turmaId", "1")).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void formatosSaoAbertos() {
        assertThat(FormatoDoRelatorio.CSV.tipoDeConteudo()).isEqualTo("text/csv;charset=UTF-8");
        assertThat(FormatoDoRelatorio.CSV.extensao()).isEqualTo("csv");
        assertThat(FormatoDoRelatorio.PDF.tipoDeConteudo()).isEqualTo("application/pdf");
        assertThat(FormatoDoRelatorio.PDF.extensao()).isEqualTo("pdf");
    }
}
