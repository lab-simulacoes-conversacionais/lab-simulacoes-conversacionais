package br.ufg.inf.labsimulacoes.metricas.aplicacao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import br.ufg.inf.labsimulacoes.acesso.UsuarioLogado;
import br.ufg.inf.labsimulacoes.eventos.RelatorioExportado;
import br.ufg.inf.labsimulacoes.metricas.dominio.FiltroDasMetricas;
import br.ufg.inf.labsimulacoes.metricas.dominio.FormatoDoRelatorio;
import br.ufg.inf.labsimulacoes.metricas.dominio.GeradorDoRelatorio;
import br.ufg.inf.labsimulacoes.metricas.dominio.GrupoMedido;
import br.ufg.inf.labsimulacoes.metricas.dominio.Medicao;
import br.ufg.inf.labsimulacoes.metricas.dominio.PedidoDoRelatorio;
import br.ufg.inf.labsimulacoes.metricas.dominio.Recorte;
import br.ufg.inf.labsimulacoes.metricas.dominio.Relatorio;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;

/** RF-32: o relatório vem da consulta do painel, é gerado no formato pedido e a exportação vai para o log (RN-35). */
class ExportacaoDoRelatorioTest {

    private static final ZoneId FUSO = ZoneId.of("America/Sao_Paulo");

    private final ConsultaDasMetricas consulta = mock(ConsultaDasMetricas.class);
    private final UsuarioLogado usuario = () -> 77L;
    private final ApplicationEventPublisher eventos = mock(ApplicationEventPublisher.class);
    private final List<Relatorio> gerados = new ArrayList<>();
    private ExportacaoDoRelatorio exportacao;

    @BeforeEach
    void montar() {
        when(consulta.total(any())).thenReturn(new Medicao.Insuficiente<>(3));
        when(consulta.comparacoes(any())).thenReturn(List.of());
        exportacao = new ExportacaoDoRelatorio(
                consulta, List.of(gerador(FormatoDoRelatorio.CSV), gerador(FormatoDoRelatorio.PDF)), usuario, eventos, FUSO);
    }

    @Test
    void geraOArquivoNoFormatoPedido() {
        var pedido = new PedidoDoRelatorio(FormatoDoRelatorio.PDF, FiltroDasMetricas.nenhum(), null);

        ExportacaoDoRelatorio.ArquivoDoRelatorio arquivo = exportacao.exportar(pedido);

        assertThat(arquivo.conteudo()).asString().isEqualTo("PDF");
        assertThat(arquivo.tipoDeConteudo()).isEqualTo("application/pdf");
        assertThat(arquivo.nome()).matches("relatorio-metricas-\\d{8}-\\d{4}\\.pdf");
        assertThat(gerados).singleElement().satisfies(relatorio -> {
            assertThat(relatorio.pedido()).isEqualTo(pedido);
            assertThat(relatorio.geradoEm().getOffset()).isEqualTo(FUSO.getRules().getOffset(Instant.now()));
        });
    }

    @Test
    void exportacaoVaiParaOLogComQuemExportouOFormatoEOsFiltros() {
        var filtro = new FiltroDasMetricas(10L, null, 30L, null, null);
        when(consulta.porRecorte(Recorte.VERSAO, filtro))
                .thenReturn(List.of(new GrupoMedido(Recorte.VERSAO, 1, new Medicao.Insuficiente<>(3))));
        Instant antes = Instant.now();

        exportacao.exportar(new PedidoDoRelatorio(FormatoDoRelatorio.CSV, filtro, Recorte.VERSAO));

        var evento = ArgumentCaptor.forClass(RelatorioExportado.class);
        verify(eventos).publishEvent(evento.capture());
        assertThat(evento.getValue().usuarioId()).isEqualTo(77L);
        assertThat(evento.getValue().formato()).isEqualTo("CSV");
        assertThat(evento.getValue().filtros())
                .isEqualTo(Map.of("cenarioId", "10", "turmaId", "30", "recorte", "VERSAO"));
        assertThat(evento.getValue().ocorridoEm()).isBetween(antes, Instant.now());
    }

    @Test
    void semRecorteSaoSoOTotalEAComparacao() {
        exportacao.exportar(new PedidoDoRelatorio(FormatoDoRelatorio.CSV, FiltroDasMetricas.nenhum(), null));

        verify(consulta, never()).porRecorte(any(), any());
        assertThat(gerados.getFirst().grupos()).isEmpty();
    }

    @Test
    void comRecorteTrazOsGruposDaConsulta() {
        var grupos = List.of(new GrupoMedido(Recorte.TURMA, 5, new Medicao.Insuficiente<>(3)));
        when(consulta.porRecorte(Recorte.TURMA, FiltroDasMetricas.nenhum())).thenReturn(grupos);

        exportacao.exportar(new PedidoDoRelatorio(FormatoDoRelatorio.CSV, FiltroDasMetricas.nenhum(), Recorte.TURMA));

        assertThat(gerados.getFirst().grupos()).isEqualTo(grupos);
    }

    /** O que não foi exportado não vai para o log. */
    @Test
    void falhaNaGeracaoNaoVaiParaOLog() {
        GeradorDoRelatorio quebrado = new GeradorDoRelatorio() {
            @Override
            public FormatoDoRelatorio formato() {
                return FormatoDoRelatorio.CSV;
            }

            @Override
            public byte[] gerar(Relatorio relatorio) {
                throw new IllegalStateException("falhou");
            }
        };
        exportacao = new ExportacaoDoRelatorio(
                consulta, List.of(quebrado, gerador(FormatoDoRelatorio.PDF)), usuario, eventos, FUSO);

        assertThatThrownBy(() -> exportacao.exportar(
                        new PedidoDoRelatorio(FormatoDoRelatorio.CSV, FiltroDasMetricas.nenhum(), null)))
                .isInstanceOf(IllegalStateException.class);
        verify(eventos, never()).publishEvent(any());
    }

    @Test
    void cadaFormatoPrecisaDeUmGerador() {
        assertThatThrownBy(() -> new ExportacaoDoRelatorio(
                        consulta, List.of(gerador(FormatoDoRelatorio.CSV)), usuario, eventos, FUSO))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void arquivosComOMesmoConteudoSaoIguais() {
        var arquivo = new ExportacaoDoRelatorio.ArquivoDoRelatorio("r.csv", "text/csv", new byte[] {1, 2, 3});
        var igual = new ExportacaoDoRelatorio.ArquivoDoRelatorio("r.csv", "text/csv", new byte[] {1, 2, 3});

        assertThat(arquivo).isEqualTo(igual).hasSameHashCodeAs(igual);
        assertThat(arquivo)
                .isNotEqualTo(new ExportacaoDoRelatorio.ArquivoDoRelatorio("r.csv", "text/csv", new byte[] {1, 2, 4}))
                .isNotEqualTo(new ExportacaoDoRelatorio.ArquivoDoRelatorio("s.csv", "text/csv", new byte[] {1, 2, 3}))
                .isNotEqualTo(new ExportacaoDoRelatorio.ArquivoDoRelatorio(
                        "r.csv", "application/pdf", new byte[] {1, 2, 3}))
                .isNotEqualTo("r.csv");
    }

    @Test
    void textoDoArquivoMostraOTamanhoENaoOsBytes() {
        var arquivo = new ExportacaoDoRelatorio.ArquivoDoRelatorio("r.csv", "text/csv", new byte[] {1, 2, 3});

        assertThat(arquivo).hasToString("ArquivoDoRelatorio[nome=r.csv, tipoDeConteudo=text/csv, bytes=3]");
    }

    private GeradorDoRelatorio gerador(FormatoDoRelatorio formato) {
        return new GeradorDoRelatorio() {
            @Override
            public FormatoDoRelatorio formato() {
                return formato;
            }

            @Override
            public byte[] gerar(Relatorio relatorio) {
                gerados.add(relatorio);
                return formato.name().getBytes();
            }
        };
    }
}
