package br.ufg.inf.labsimulacoes.metricas.aplicacao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import br.ufg.inf.labsimulacoes.InfraestruturaDeTeste;
import br.ufg.inf.labsimulacoes.metricas.dominio.FiltroDasMetricas;
import br.ufg.inf.labsimulacoes.metricas.dominio.FormatoDoRelatorio;
import br.ufg.inf.labsimulacoes.metricas.dominio.PedidoDoRelatorio;
import br.ufg.inf.labsimulacoes.metricas.dominio.Periodo;
import br.ufg.inf.labsimulacoes.metricas.dominio.Recorte;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * Critérios de aceite do RF-32: o relatório é gerado sob demanda, sem ser guardado (RNF-14), e a exportação fica
 * registrada no log com quem exportou, o formato e os filtros (RN-35). Sem {@code @Transactional} no teste, porque o
 * log é gravado depois que a transação da exportação termina, em outra thread, como no sistema real. O log não pode
 * ser apagado, então cada teste usa um usuário só seu.
 */
@SpringBootTest
@Import(InfraestruturaDeTeste.class)
class ExportacaoNoLogTest {

    private static final Periodo JUNHO_DE_2001 = new Periodo(LocalDate.of(2001, 6, 1), LocalDate.of(2001, 6, 30));

    @Autowired
    private ExportacaoDoRelatorio exportacao;

    @Autowired
    private JdbcTemplate jdbc;

    @AfterEach
    void sair() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void exportacaoDoCuradorVaiParaOLog() {
        long curador = entrar("CURADOR");

        var arquivo = exportacao.exportar(new PedidoDoRelatorio(
                FormatoDoRelatorio.PDF, FiltroDasMetricas.doPeriodo(JUNHO_DE_2001), Recorte.TURMA));

        assertThat(arquivo.conteudo()).isNotEmpty();
        Map<String, Object> linha = await().atMost(Duration.ofSeconds(5))
                .until(() -> linhasDoLog(curador), linhas -> !linhas.isEmpty())
                .getFirst();
        assertThat(linha.get("entidade")).isEqualTo("relatorio");
        assertThat(linha.get("entidade_id")).isNull();
        assertThat(linha.get("detalhes").toString())
                .contains("\"formato\": \"PDF\"", "\"inicio\": \"2001-06-01\"", "\"fim\": \"2001-06-30\"",
                        "\"recorte\": \"TURMA\"");
    }

    /** O professor exporta os agregados da escola, como vê no painel, com a visão restrita. */
    @Test
    void exportacaoDoProfessorVaiParaOLog() {
        long professor = entrar("PROFESSOR");

        exportacao.exportar(new PedidoDoRelatorio(
                FormatoDoRelatorio.CSV, FiltroDasMetricas.doPeriodo(JUNHO_DE_2001), Recorte.CENARIO));

        await().atMost(Duration.ofSeconds(5)).until(() -> linhasDoLog(professor), linhas -> linhas.size() == 1);
    }

    /** As regras do painel valem para o arquivo: o professor não exporta por turma, e a recusa não vai para o log. */
    @Test
    void professorNaoExportaPorTurma() throws InterruptedException {
        long professor = entrar("PROFESSOR");

        assertThatThrownBy(() -> exportacao.exportar(new PedidoDoRelatorio(
                        FormatoDoRelatorio.CSV, FiltroDasMetricas.doPeriodo(JUNHO_DE_2001), Recorte.TURMA)))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> exportacao.exportar(new PedidoDoRelatorio(
                        FormatoDoRelatorio.CSV, new FiltroDasMetricas(null, null, 1L, null, null), null)))
                .isInstanceOf(AccessDeniedException.class);
        Thread.sleep(300);
        assertThat(linhasDoLog(professor)).isEmpty();
    }

    @Test
    void administradorNaoExporta() {
        entrar("ADMINISTRADOR");

        assertThatThrownBy(() -> exportacao.exportar(
                        new PedidoDoRelatorio(FormatoDoRelatorio.CSV, FiltroDasMetricas.nenhum(), null)))
                .isInstanceOf(AccessDeniedException.class);
    }

    /** Um usuário de verdade, porque o log guarda o id de quem exportou. */
    private long entrar(String perfil) {
        String email = UUID.randomUUID() + "@escola.test";
        long id = jdbc.queryForObject(
                "INSERT INTO usuario (nome, email, senha_hash) VALUES ('Nome', ?, 'hash') RETURNING id", Long.class, email);
        jdbc.update("INSERT INTO usuario_perfil (usuario_id, perfil) VALUES (?, ?)", id, perfil);
        SecurityContextHolder.getContext().setAuthentication(new TestingAuthenticationToken(email, null, "ROLE_" + perfil));
        return id;
    }

    private List<Map<String, Object>> linhasDoLog(long usuario) {
        return jdbc.queryForList("""
                SELECT entidade, entidade_id, detalhes::text AS detalhes
                FROM log_auditoria WHERE acao = 'EXPORTAR_RELATORIO' AND usuario_id = ?""", usuario);
    }
}
