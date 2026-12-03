package br.ufg.inf.labsimulacoes.metricas.infraestrutura;

import br.ufg.inf.labsimulacoes.metricas.dominio.ComparacaoMedida;
import br.ufg.inf.labsimulacoes.metricas.dominio.DesempenhoNoQuiz;
import br.ufg.inf.labsimulacoes.metricas.dominio.Engajamento;
import br.ufg.inf.labsimulacoes.metricas.dominio.FiltroDasMetricas;
import br.ufg.inf.labsimulacoes.metricas.dominio.ForaDasMetricas;
import br.ufg.inf.labsimulacoes.metricas.dominio.FormatoDoRelatorio;
import br.ufg.inf.labsimulacoes.metricas.dominio.GrupoMedido;
import br.ufg.inf.labsimulacoes.metricas.dominio.Indicadores;
import br.ufg.inf.labsimulacoes.metricas.dominio.IndicadoresDoTipo;
import br.ufg.inf.labsimulacoes.metricas.dominio.Medicao;
import br.ufg.inf.labsimulacoes.metricas.dominio.PedidoDoRelatorio;
import br.ufg.inf.labsimulacoes.metricas.dominio.Recorte;
import br.ufg.inf.labsimulacoes.metricas.dominio.Relatorio;
import br.ufg.inf.labsimulacoes.metricas.dominio.TaxaDeErros;
import br.ufg.inf.labsimulacoes.metricas.dominio.TipoDaSessao;
import br.ufg.inf.labsimulacoes.metricas.dominio.Uso;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

/** Um relatório com o total, um grupo de turma insuficiente e uma comparação insuficiente, para os geradores. */
final class RelatoriosDeTeste {

    static final OffsetDateTime GERADO_EM = OffsetDateTime.of(2026, 12, 3, 14, 30, 0, 0, ZoneOffset.ofHours(-3));

    static final Indicadores INDICADORES = new Indicadores(
            new IndicadoresDoTipo(
                    TipoDaSessao.SIMULACAO,
                    new Engajamento(2, List.of(0, 1, 0, 1, 0)),
                    new Uso(2, 16, 12, 2700, 300),
                    new DesempenhoNoQuiz(1, 20, 40, 30)),
            new IndicadoresDoTipo(TipoDaSessao.CONTROLE, Engajamento.vazio(), Uso.vazio(), DesempenhoNoQuiz.vazio()),
            new TaxaDeErros(2, 12, 1),
            ForaDasMetricas.nada());

    private RelatoriosDeTeste() {}

    static Relatorio relatorio(FormatoDoRelatorio formato) {
        return new Relatorio(
                new PedidoDoRelatorio(formato, FiltroDasMetricas.nenhum(), Recorte.TURMA),
                GERADO_EM,
                new Medicao.Disponivel<>(INDICADORES),
                List.of(new GrupoMedido(Recorte.TURMA, 42, new Medicao.Insuficiente<>(3))),
                List.of(new ComparacaoMedida(7, "8º ano", new Medicao.Insuficiente<>(3))));
    }
}
