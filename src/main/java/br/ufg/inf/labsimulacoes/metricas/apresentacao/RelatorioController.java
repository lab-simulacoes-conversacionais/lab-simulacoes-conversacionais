package br.ufg.inf.labsimulacoes.metricas.apresentacao;

import br.ufg.inf.labsimulacoes.metricas.aplicacao.ExportacaoDoRelatorio;
import br.ufg.inf.labsimulacoes.metricas.dominio.FiltroDasMetricas;
import br.ufg.inf.labsimulacoes.metricas.dominio.FormatoDoRelatorio;
import br.ufg.inf.labsimulacoes.metricas.dominio.PedidoDoRelatorio;
import br.ufg.inf.labsimulacoes.metricas.dominio.Periodo;
import br.ufg.inf.labsimulacoes.metricas.dominio.Recorte;
import br.ufg.inf.labsimulacoes.metricas.dominio.RecorteForaDoRelatorio;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * O download dos relatórios agregados em CSV e PDF (RF-32). Os filtros vêm na query string, com os mesmos nomes dos
 * filtros do painel (#54): {@code cenario}, {@code versao}, {@code turma}, {@code sessao}, {@code inicio} e
 * {@code fim}, as datas no formato {@code AAAA-MM-DD}, e {@code recorte} ({@code VERSAO}, {@code CENARIO} ou
 * {@code TURMA}). Quem pode pedir o quê é decidido pelo caso de uso, com as regras do painel.
 *
 * <p>O arquivo é gerado a cada pedido e não fica em nenhum cache (RNF-14).
 */
@Controller
class RelatorioController {

    private static final MediaType TEXTO = new MediaType(MediaType.TEXT_PLAIN, StandardCharsets.UTF_8);

    private final ExportacaoDoRelatorio exportacao;

    RelatorioController(ExportacaoDoRelatorio exportacao) {
        this.exportacao = exportacao;
    }

    @GetMapping("/metricas/relatorio.csv")
    ResponseEntity<byte[]> csv(
            @RequestParam(required = false) Long cenario,
            @RequestParam(required = false) Long versao,
            @RequestParam(required = false) Long turma,
            @RequestParam(required = false) Long sessao,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate inicio,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fim,
            @RequestParam(required = false) Recorte recorte) {
        return baixar(FormatoDoRelatorio.CSV, cenario, versao, turma, sessao, inicio, fim, recorte);
    }

    @GetMapping("/metricas/relatorio.pdf")
    ResponseEntity<byte[]> pdf(
            @RequestParam(required = false) Long cenario,
            @RequestParam(required = false) Long versao,
            @RequestParam(required = false) Long turma,
            @RequestParam(required = false) Long sessao,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate inicio,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fim,
            @RequestParam(required = false) Recorte recorte) {
        return baixar(FormatoDoRelatorio.PDF, cenario, versao, turma, sessao, inicio, fim, recorte);
    }

    /** O recorte por sessão, que o relatório agregado não aceita. */
    @ExceptionHandler(RecorteForaDoRelatorio.class)
    ResponseEntity<String> recorteForaDoRelatorio(RecorteForaDoRelatorio recusa) {
        return ResponseEntity.badRequest().contentType(TEXTO).body(recusa.getMessage());
    }

    /** O período sem uma das pontas, ou que termina antes de começar. */
    @ExceptionHandler(PeriodoInvalido.class)
    ResponseEntity<String> periodoInvalido(PeriodoInvalido recusa) {
        return ResponseEntity.badRequest().contentType(TEXTO).body(recusa.getMessage());
    }

    private ResponseEntity<byte[]> baixar(
            FormatoDoRelatorio formato,
            Long cenario,
            Long versao,
            Long turma,
            Long sessao,
            LocalDate inicio,
            LocalDate fim,
            Recorte recorte) {
        var filtro = new FiltroDasMetricas(cenario, versao, turma, sessao, periodo(inicio, fim));
        ExportacaoDoRelatorio.ArquivoDoRelatorio arquivo =
                exportacao.exportar(new PedidoDoRelatorio(formato, filtro, recorte));
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(arquivo.tipoDeConteudo()))
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(arquivo.nome()).build().toString())
                .cacheControl(CacheControl.noStore())
                .body(arquivo.conteudo());
    }

    private static Periodo periodo(LocalDate inicio, LocalDate fim) {
        if (inicio == null && fim == null) {
            return null;
        }
        if (inicio == null || fim == null) {
            throw new PeriodoInvalido("Informe o início e o fim do período, ou nenhum dos dois.");
        }
        if (fim.isBefore(inicio)) {
            throw new PeriodoInvalido("O fim do período não pode ser antes do início.");
        }
        return new Periodo(inicio, fim);
    }

    static class PeriodoInvalido extends RuntimeException {

        PeriodoInvalido(String mensagem) {
            super(mensagem);
        }
    }
}
