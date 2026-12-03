package br.ufg.inf.labsimulacoes.metricas.apresentacao;

import br.ufg.inf.labsimulacoes.acesso.TurmaDaEscola;
import br.ufg.inf.labsimulacoes.acesso.TurmasDaEscola;
import br.ufg.inf.labsimulacoes.cenarios.BibliotecaDeCenarios;
import br.ufg.inf.labsimulacoes.cenarios.CenarioDaBiblioteca;
import br.ufg.inf.labsimulacoes.cenarios.CenariosAprovados;
import br.ufg.inf.labsimulacoes.cenarios.PaginaDaBiblioteca;
import br.ufg.inf.labsimulacoes.metricas.aplicacao.ConsultaDasMetricas;
import br.ufg.inf.labsimulacoes.metricas.dominio.ComparacaoComAulaExpositiva;
import br.ufg.inf.labsimulacoes.metricas.dominio.ComparacaoMedida;
import br.ufg.inf.labsimulacoes.metricas.dominio.DesempenhoNoQuiz;
import br.ufg.inf.labsimulacoes.metricas.dominio.FiltroDasMetricas;
import br.ufg.inf.labsimulacoes.metricas.dominio.GrupoMedido;
import br.ufg.inf.labsimulacoes.metricas.dominio.Indicadores;
import br.ufg.inf.labsimulacoes.metricas.dominio.IndicadoresDoTipo;
import br.ufg.inf.labsimulacoes.metricas.dominio.Medicao;
import br.ufg.inf.labsimulacoes.metricas.dominio.Periodo;
import br.ufg.inf.labsimulacoes.metricas.dominio.Razao;
import br.ufg.inf.labsimulacoes.metricas.dominio.Recorte;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.NumberFormat;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * O painel de métricas (RF-31), com os filtros por cenário, turma, sessão e período, os gráficos e os botões de
 * exportação em CSV e PDF (RF-32), como no protótipo. Os números vêm da {@link ConsultaDasMetricas}, com as regras de
 * quem vê o quê: o professor vê só os agregados da escola, sem filtro por turma nem por sessão, e cada conjunto com
 * sessões de menos vem sem número. Por isso os filtros de turma e de sessão, e o recorte por turma, só aparecem e só
 * valem para o curador; para o professor, são ignorados, em vez de recusar a tela inteira.
 *
 * <p>O período vem de uma opção pronta, contada até hoje no fuso da escola, ou das duas datas (personalizado). Os
 * botões de exportar levam os mesmos filtros e o mesmo recorte para {@code /metricas/relatorio.csv} e {@code .pdf}.
 *
 * <p>Nada é mostrado por professor (RN-31): os grupos vêm na ordem da consulta, por id.
 */
@Controller
class PainelDeMetricasController {

    static final String PERIODO_PADRAO = "30";

    /** As opções prontas de período, na ordem da lista. */
    static final Map<String, String> PERIODOS = periodos();

    private static final Locale BRASIL = Locale.forLanguageTag("pt-BR");
    private static final String SEM_VALOR = "—";

    private final ConsultaDasMetricas consulta;
    private final TurmasDaEscola turmas;
    private final BibliotecaDeCenarios biblioteca;
    private final CenariosAprovados cenarios;
    private final ZoneId fuso;

    PainelDeMetricasController(
            ConsultaDasMetricas consulta,
            TurmasDaEscola turmas,
            BibliotecaDeCenarios biblioteca,
            CenariosAprovados cenarios,
            @Value("${metricas.indicadores.fuso}") ZoneId fuso) {
        this.consulta = consulta;
        this.turmas = turmas;
        this.biblioteca = biblioteca;
        this.cenarios = cenarios;
        this.fuso = fuso;
    }

    @GetMapping("/metricas")
    String painel(
            @RequestParam(required = false) Long cenario,
            @RequestParam(required = false) Long turma,
            @RequestParam(required = false) Long sessao,
            @RequestParam(required = false) String periodo,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate inicio,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fim,
            @RequestParam(required = false) Recorte recorte,
            Authentication autenticacao,
            Model modelo) {
        boolean curador = autenticacao.getAuthorities().stream()
                .anyMatch(papel -> "ROLE_CURADOR".equals(papel.getAuthority()));
        if (!curador) {
            turma = null;
            sessao = null;
        }
        if (recorte == null || recorte == Recorte.SESSAO || (recorte == Recorte.TURMA && !curador)) {
            recorte = Recorte.CENARIO;
        }
        String opcao = periodo != null && (PERIODOS.containsKey(periodo) || "personalizado".equals(periodo))
                ? periodo
                : inicio != null || fim != null ? "personalizado" : PERIODO_PADRAO;

        List<TurmaDaEscola> listaDeTurmas = curador ? turmas.listar() : List.of();
        Map<Long, String> nomesDosCenarios = nomesDosCenarios();
        if (cenario != null) {
            nomesDosCenarios.putIfAbsent(cenario, "Cenário nº " + cenario);
        }
        modelo.addAttribute("cenarios", nomesDosCenarios);
        modelo.addAttribute("turmas", listaDeTurmas);
        modelo.addAttribute("periodos", PERIODOS);
        var recortes = new LinkedHashMap<Recorte, String>();
        recortes.put(Recorte.CENARIO, "Por cenário");
        recortes.put(Recorte.VERSAO, "Por versão");
        if (curador) {
            recortes.put(Recorte.TURMA, "Por turma");
        }
        modelo.addAttribute("recortes", recortes);
        modelo.addAttribute("cenarioEscolhido", cenario);
        modelo.addAttribute("turmaEscolhida", turma);
        modelo.addAttribute("sessaoEscolhida", sessao);
        modelo.addAttribute("periodoEscolhido", opcao);
        modelo.addAttribute("recorteEscolhido", recorte);
        modelo.addAttribute("tituloDoRecorte", recortes.get(recorte));

        Periodo intervalo;
        if ("personalizado".equals(opcao)) {
            modelo.addAttribute("inicio", inicio);
            modelo.addAttribute("fim", fim);
            if (inicio == null || fim == null) {
                modelo.addAttribute("erroDoPeriodo", "Informe o início e o fim do período.");
                return "metricas/painel";
            }
            if (fim.isBefore(inicio)) {
                modelo.addAttribute("erroDoPeriodo", "O fim do período não pode ser antes do início.");
                return "metricas/painel";
            }
            intervalo = new Periodo(inicio, fim);
        } else {
            intervalo = periodoPronto(opcao, LocalDate.now(fuso));
        }
        var filtro = new FiltroDasMetricas(cenario, null, turma, sessao, intervalo);

        modelo.addAttribute("exportacao", consultaDaExportacao(filtro, recorte));
        modelo.addAttribute("descricaoDoPeriodo", intervalo == null
                ? "Todo o período"
                : "De " + data(intervalo.inicio()) + " a " + data(intervalo.fim()));

        Medicao<Indicadores> total = consulta.total(filtro);
        if (total instanceof Medicao.Insuficiente<Indicadores> insuficiente) {
            modelo.addAttribute("minimoDeSessoes", insuficiente.minimoDeSessoes());
        } else {
            Indicadores indicadores = total.disponivel();
            modelo.addAttribute("cartoes", cartoes(indicadores));
            modelo.addAttribute("foraDasMetricas", indicadores.fora().sessoesSemNota());
            modelo.addAttribute("engajamento", Map.of(
                    "simulacao", indicadores.simulacao().engajamento().distribuicao(),
                    "controle", indicadores.controle().engajamento().distribuicao()));
        }

        Rotulos rotulos = new Rotulos(nomesDosCenarios, listaDeTurmas);
        modelo.addAttribute("comparacao", comparacao(consulta.comparacoes(filtro), rotulos));
        modelo.addAttribute("grupos", consulta.porRecorte(recorte, filtro).stream()
                .map(grupo -> linha(grupo, rotulos))
                .toList());
        return "metricas/painel";
    }

    /** {@code null} é todo o período; os demais terminam hoje, no fuso da escola. */
    static Periodo periodoPronto(String opcao, LocalDate hoje) {
        return switch (opcao) {
            case "30" -> new Periodo(hoje.minusDays(29), hoje);
            case "90" -> new Periodo(hoje.minusDays(89), hoje);
            case "ano" -> new Periodo(hoje.withDayOfYear(1), hoje);
            default -> null;
        };
    }

    private static Map<String, String> periodos() {
        var periodos = new LinkedHashMap<String, String>();
        periodos.put("30", "Últimos 30 dias");
        periodos.put("90", "Últimos 90 dias");
        periodos.put("ano", "Este ano");
        periodos.put("tudo", "Todo o período");
        return Collections.unmodifiableMap(periodos);
    }

    /** Os cenários aprovados da biblioteca, por título, para a lista do filtro e os rótulos dos gráficos. */
    private Map<Long, String> nomesDosCenarios() {
        var nomes = new LinkedHashMap<Long, String>();
        int pagina = 0;
        PaginaDaBiblioteca resultado;
        do {
            resultado = biblioteca.listar(pagina++, BibliotecaDeCenarios.TAMANHO_MAXIMO_DA_PAGINA);
            for (CenarioDaBiblioteca cenario : resultado.cenarios()) {
                nomes.put(cenario.cenarioId(), cenario.titulo());
            }
        } while (resultado.temProxima());
        return nomes;
    }

    /** Os filtros na query string do relatório, com os nomes que o RelatorioController lê. */
    private static String consultaDaExportacao(FiltroDasMetricas filtro, Recorte recorte) {
        var consulta = UriComponentsBuilder.newInstance();
        Optional.ofNullable(filtro.cenarioId()).ifPresent(id -> consulta.queryParam("cenario", id));
        Optional.ofNullable(filtro.turmaId()).ifPresent(id -> consulta.queryParam("turma", id));
        Optional.ofNullable(filtro.sessaoId()).ifPresent(id -> consulta.queryParam("sessao", id));
        Optional.ofNullable(filtro.periodo()).ifPresent(periodo -> consulta
                .queryParam("inicio", periodo.inicio())
                .queryParam("fim", periodo.fim()));
        consulta.queryParam("recorte", recorte);
        return consulta.build().encode().toUriString();
    }

    /** Os quatro cartões do topo, como no protótipo: engajamento e quiz das simulações, erros e sessões. */
    private static List<Cartao> cartoes(Indicadores indicadores) {
        IndicadoresDoTipo simulacao = indicadores.simulacao();
        IndicadoresDoTipo controle = indicadores.controle();
        long confirmadas = indicadores.taxaDeErros().confirmadas();
        long pendentes = indicadores.taxaDeErros().pendentes();
        int sessoesDeSimulacao = simulacao.engajamento().sessoes();
        int sessoesDeControle = controle.engajamento().sessoes();
        return List.of(
                new Cartao("1–5", "Engajamento médio", decimal(simulacao.engajamento().media()),
                        "Nas simulações · " + plural(sessoesDeSimulacao, "sessão", "sessões")),
                new Cartao("%", "Acerto no quiz", percentual(simulacao.quiz().taxaDeAcerto()),
                        "Base: " + plural(simulacao.quiz().respostas(), "resposta", "respostas")),
                new Cartao("!", "Taxa de erros factuais", percentual(indicadores.taxaDeErros().taxa()),
                        plural(confirmadas, "sinalização confirmada", "sinalizações confirmadas")
                                + (pendentes > 0 ? " · " + pendentes + " em triagem" : "")),
                new Cartao("#", "Nº de sessões", String.valueOf(sessoesDeSimulacao + sessoesDeControle),
                        sessoesDeSimulacao + " com simulação · " + sessoesDeControle + " controle"));
    }

    /** RN-30: o acerto no mesmo quiz, por versão e série, e a diferença média entre os lados que podem ser vistos. */
    private Map<String, Object> comparacao(List<ComparacaoMedida> comparacoes, Rotulos rotulos) {
        List<String> rotulosDosGrupos = new ArrayList<>();
        List<Double> simulacao = new ArrayList<>();
        List<Double> controle = new ArrayList<>();
        long acertosSim = 0, respostasSim = 0, acertosCtl = 0, respostasCtl = 0;
        int insuficientes = 0;
        for (ComparacaoMedida medida : comparacoes) {
            if (!(medida.comparacao() instanceof Medicao.Disponivel<ComparacaoComAulaExpositiva> disponivel)) {
                insuficientes++;
                continue;
            }
            DesempenhoNoQuiz sim = disponivel.valor().simulacao().quiz();
            DesempenhoNoQuiz ctl = disponivel.valor().controle().quiz();
            rotulosDosGrupos.add(rotulos.daVersao(medida.versaoId()) + " · " + medida.anoSerie());
            simulacao.add(pontos(sim.taxaDeAcerto()));
            controle.add(pontos(ctl.taxaDeAcerto()));
            acertosSim += sim.acertos();
            respostasSim += sim.respostas();
            acertosCtl += ctl.acertos();
            respostasCtl += ctl.respostas();
        }
        var dados = new HashMap<String, Object>();
        dados.put("rotulos", rotulosDosGrupos);
        dados.put("simulacao", simulacao);
        dados.put("controle", controle);
        dados.put("insuficientes", insuficientes);
        dados.put("diferenca", null);
        dados.put("diferencaPositiva", false);
        Double sim = pontos(new Razao(acertosSim, respostasSim));
        Double ctl = pontos(new Razao(acertosCtl, respostasCtl));
        if (sim != null && ctl != null) {
            double diferenca = Math.round((sim - ctl) * 10) / 10.0;
            dados.put("diferenca", (diferenca > 0 ? "+" : "") + decimal(BigDecimal.valueOf(diferenca), 1));
            dados.put("diferencaPositiva", diferenca >= 0);
        }
        return dados;
    }

    private static Linha linha(GrupoMedido grupo, Rotulos rotulos) {
        String nome = switch (grupo.recorte()) {
            case CENARIO -> rotulos.doCenario(grupo.id());
            case VERSAO -> rotulos.daVersao(grupo.id());
            case TURMA -> rotulos.daTurma(grupo.id());
            case SESSAO -> "Sessão nº " + grupo.id();
        };
        if (!(grupo.indicadores() instanceof Medicao.Disponivel<Indicadores> disponivel)) {
            return new Linha(nome, null, null, null, null);
        }
        Indicadores indicadores = disponivel.valor();
        IndicadoresDoTipo simulacao = indicadores.simulacao();
        return new Linha(
                nome,
                String.valueOf(simulacao.engajamento().sessoes() + indicadores.controle().engajamento().sessoes()),
                decimal(simulacao.engajamento().media()),
                percentual(simulacao.quiz().taxaDeAcerto()),
                percentual(indicadores.taxaDeErros().taxa()));
    }

    /** O valor em pontos percentuais, com uma casa, ou {@code null} sem base. */
    private static Double pontos(Razao razao) {
        return razao.valor().map(valor -> valor.movePointRight(2).setScale(1, RoundingMode.HALF_EVEN))
                .map(BigDecimal::doubleValue)
                .orElse(null);
    }

    private static String percentual(Razao razao) {
        Double pontos = pontos(razao);
        return pontos == null ? SEM_VALOR : decimal(BigDecimal.valueOf(pontos), 1) + "%";
    }

    private static String decimal(Razao razao) {
        return razao.valor().map(valor -> decimal(valor, 1)).orElse(SEM_VALOR);
    }

    private static String decimal(BigDecimal valor, int casas) {
        NumberFormat formato = NumberFormat.getNumberInstance(BRASIL);
        formato.setMinimumFractionDigits(casas);
        formato.setMaximumFractionDigits(casas);
        return formato.format(valor);
    }

    private static String plural(long quantidade, String singular, String plural) {
        return quantidade + " " + (quantidade == 1 ? singular : plural);
    }

    private static String data(LocalDate dia) {
        return String.format("%02d/%02d/%d", dia.getDayOfMonth(), dia.getMonthValue(), dia.getYear());
    }

    /** Um cartão do topo: o ícone, o nome do indicador, o valor e a base dele. */
    record Cartao(String icone, String nome, String valor, String base) {}

    /** Uma linha da tabela do recorte; os números vêm {@code null} no grupo com sessões de menos. */
    record Linha(String grupo, String sessoes, String engajamento, String acerto, String erros) {}

    /** Os nomes dos grupos, sem repetir a consulta da mesma versão. */
    private final class Rotulos {

        private final Map<Long, String> cenariosPorId;
        private final Map<Long, String> turmasPorId = new HashMap<>();
        private final Map<Long, String> versoes = new HashMap<>();

        Rotulos(Map<Long, String> cenariosPorId, List<TurmaDaEscola> turmasDaEscola) {
            this.cenariosPorId = cenariosPorId;
            turmasDaEscola.forEach(t -> turmasPorId.put(t.id(), t.rotulo() + " · " + t.turno()));
        }

        String doCenario(long id) {
            return cenariosPorId.getOrDefault(id, "Cenário nº " + id);
        }

        String daTurma(long id) {
            return turmasPorId.getOrDefault(id, "Turma nº " + id);
        }

        String daVersao(long id) {
            return versoes.computeIfAbsent(id, versaoId -> cenarios.versaoAprovada(versaoId)
                    .map(versao -> versao.titulo() + " (v" + versao.numero() + ")")
                    .orElse("Versão nº " + versaoId));
        }
    }
}
