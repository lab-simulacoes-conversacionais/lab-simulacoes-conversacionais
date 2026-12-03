package br.ufg.inf.labsimulacoes.metricas.apresentacao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import br.ufg.inf.labsimulacoes.InfraestruturaDeTeste;
import br.ufg.inf.labsimulacoes.metricas.dominio.Periodo;
import br.ufg.inf.labsimulacoes.metricas.dominio.Recorte;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.UUID;
import jakarta.servlet.Filter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

/** O painel de métricas (RF-31) e os links de exportação (RF-32) por MockMvc, com a segurança real. */
@SpringBootTest
@Import(InfraestruturaDeTeste.class)
@Transactional
class PainelPelaTelaTest {

    @Autowired
    private WebApplicationContext contexto;

    @Autowired
    @Qualifier("springSecurityFilterChain")
    private Filter seguranca;

    @Autowired
    private JdbcTemplate jdbc;

    private MockMvc mvc;

    @BeforeEach
    void montarMockMvc() {
        mvc = MockMvcBuilders.webAppContextSetup(contexto).addFilters(seguranca).build();
    }

    @Test
    void curadorVeOsFiltrosDeTurmaESessaoEOsBotoesDeExportar() throws Exception {
        mvc.perform(get("/metricas")
                        .param("cenario", "7")
                        .param("turma", "2")
                        .param("periodo", "personalizado")
                        .param("inicio", "2001-06-01")
                        .param("fim", "2001-06-30")
                        .param("recorte", "TURMA")
                        .session(logado("CURADOR")))
                .andExpect(status().isOk())
                .andExpect(model().attribute("recorteEscolhido", Recorte.TURMA))
                .andExpect(content().string(containsString("id=\"metric-class\"")))
                .andExpect(content().string(containsString("id=\"metric-session\"")))
                .andExpect(content().string(containsString(
                        "/metricas/relatorio.csv?cenario=7&amp;turma=2&amp;inicio=2001-06-01&amp;fim=2001-06-30"
                                + "&amp;recorte=TURMA")))
                .andExpect(content().string(containsString("/metricas/relatorio.pdf?cenario=7")))
                .andExpect(content().string(containsString("/webjars/chart.js/dist/chart.umd.js")));
    }

    /** Com sessões no filtro: os cartões, a tabela do recorte e os dados dos dois gráficos chegam à tela. */
    @Test
    void curadorVeOsNumerosEOsDadosDosGraficos() throws Exception {
        long turma = jdbc.queryForObject("""
                INSERT INTO turma (escola, ano_serie, turno, rotulo)
                VALUES ('Escola Painel', '8º ano', 'Manhã', '8º Z') RETURNING id""", Long.class);
        long versao = -54_000L;
        for (int i = 1; i <= 4; i++) {
            String tipo = i <= 2 ? "SIMULACAO" : "CONTROLE";
            long sessao = -54_000L - i;
            jdbc.update("""
                    INSERT INTO metrica_sessao VALUES (?, ?, ?, ?, 4, 10, 10, 1800, 60,
                        '2001-06-12T14:00:00Z', '2001-06-12T15:00:00Z', '2001-06-12T15:00:00Z')""",
                    sessao, versao, turma, tipo);
            jdbc.update("INSERT INTO metrica_quiz VALUES (?, 20, 3, 60, ?, '2001-06-12T15:00:00Z')",
                    sessao, i <= 2 ? 48 : 36);
        }

        mvc.perform(get("/metricas")
                        .param("periodo", "personalizado")
                        .param("inicio", "2001-06-12")
                        .param("fim", "2001-06-12")
                        .param("recorte", "VERSAO")
                        .session(logado("CURADOR")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("80,0%")))
                .andExpect(content().string(containsString("2 com simulação · 2 controle")))
                .andExpect(content().string(containsString("<h2>Por versão</h2>")))
                .andExpect(content().string(containsString("Versão nº -54000")))
                .andExpect(content().string(containsString("+20,0 pontos percentuais")))
                .andExpect(content().string(containsString("\"simulacao\":[80.0]")))
                .andExpect(content().string(containsString("</html>")));
    }

    @Test
    void professorNaoFiltraNemAgrupaPorTurmaOuSessao() throws Exception {
        mvc.perform(get("/metricas")
                        .param("turma", "2")
                        .param("sessao", "9")
                        .param("recorte", "TURMA")
                        .session(logado("PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(model().attribute("turmaEscolhida", (Object) null))
                .andExpect(model().attribute("sessaoEscolhida", (Object) null))
                .andExpect(model().attribute("recorteEscolhido", Recorte.CENARIO))
                .andExpect(content().string(not(containsString("id=\"metric-class\""))))
                .andExpect(content().string(not(containsString("turma=2"))))
                .andExpect(content().string(containsString("escola toda")));
    }

    @Test
    void periodoPersonalizadoIncompletoMostraOErroSemNumeros() throws Exception {
        mvc.perform(get("/metricas")
                        .param("periodo", "personalizado")
                        .param("inicio", "2001-06-01")
                        .session(logado("CURADOR")))
                .andExpect(status().isOk())
                .andExpect(model().attribute("erroDoPeriodo", "Informe o início e o fim do período."))
                .andExpect(model().attributeDoesNotExist("exportacao", "grupos"));
    }

    @Test
    void periodoInvertidoMostraOErro() throws Exception {
        mvc.perform(get("/metricas")
                        .param("periodo", "personalizado")
                        .param("inicio", "2001-06-30")
                        .param("fim", "2001-06-01")
                        .session(logado("CURADOR")))
                .andExpect(status().isOk())
                .andExpect(model().attribute("erroDoPeriodo", "O fim do período não pode ser antes do início."));
    }

    @Test
    void administradorNaoAbreOPainel() throws Exception {
        mvc.perform(get("/metricas").session(logado("ADMINISTRADOR"))).andExpect(status().isForbidden());
    }

    @Test
    void periodosProntosTerminamHoje() {
        LocalDate hoje = LocalDate.of(2026, 12, 3);
        assertThat(PainelDeMetricasController.periodoPronto("30", hoje))
                .isEqualTo(new Periodo(LocalDate.of(2026, 11, 4), hoje));
        assertThat(PainelDeMetricasController.periodoPronto("90", hoje))
                .isEqualTo(new Periodo(LocalDate.of(2026, 9, 5), hoje));
        assertThat(PainelDeMetricasController.periodoPronto("ano", hoje))
                .isEqualTo(new Periodo(LocalDate.of(2026, 1, 1), hoje));
        assertThat(PainelDeMetricasController.periodoPronto("tudo", hoje)).isNull();
    }

    private MockHttpSession logado(String... perfis) {
        String email = UUID.randomUUID() + "@escola.test";
        long id = jdbc.queryForObject(
                "INSERT INTO usuario (nome, email, senha_hash) VALUES ('Nome', ?, 'hash') RETURNING id", Long.class, email);
        for (String perfil : perfis) {
            jdbc.update("INSERT INTO usuario_perfil (usuario_id, perfil) VALUES (?, ?)", id, perfil);
        }
        var autenticacao = UsernamePasswordAuthenticationToken.authenticated(
                email, null, Arrays.stream(perfis).map(p -> new SimpleGrantedAuthority("ROLE_" + p)).toList());
        var sessao = new MockHttpSession();
        sessao.setAttribute(
                HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY, new SecurityContextImpl(autenticacao));
        return sessao;
    }
}
