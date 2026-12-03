package br.ufg.inf.labsimulacoes.metricas.apresentacao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.matchesPattern;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import br.ufg.inf.labsimulacoes.InfraestruturaDeTeste;
import java.nio.charset.StandardCharsets;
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

/**
 * O download dos relatórios (RF-32) por MockMvc, com a segurança real. O registro no log é conferido em
 * {@code ExportacaoNoLogTest}; aqui, cada teste desfaz o que gravou.
 */
@SpringBootTest
@Import(InfraestruturaDeTeste.class)
@Transactional
class RelatorioPelaTelaTest {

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
    void curadorBaixaOCsv() throws Exception {
        byte[] corpo = mvc.perform(get("/metricas/relatorio.csv").session(logado("CURADOR")))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "text/csv;charset=UTF-8"))
                .andExpect(header().string("Content-Disposition",
                        matchesPattern("attachment; filename=\"relatorio-metricas-\\d{8}-\\d{4}\\.csv\"")))
                .andExpect(header().string("Cache-Control", containsString("no-store")))
                .andReturn().getResponse().getContentAsByteArray();

        assertThat(new String(corpo, StandardCharsets.UTF_8)).startsWith("﻿Seção,Grupo,Tipo,Indicador,Valor");
    }

    @Test
    void curadorBaixaOPdfComFiltrosERecorte() throws Exception {
        byte[] corpo = mvc.perform(get("/metricas/relatorio.pdf")
                        .param("cenario", "1")
                        .param("turma", "2")
                        .param("inicio", "2001-06-01")
                        .param("fim", "2001-06-30")
                        .param("recorte", "VERSAO")
                        .session(logado("CURADOR")))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "application/pdf"))
                .andExpect(header().string("Content-Disposition", containsString(".pdf\"")))
                .andReturn().getResponse().getContentAsByteArray();

        assertThat(new String(Arrays.copyOf(corpo, 5), StandardCharsets.US_ASCII)).isEqualTo("%PDF-");
    }

    @Test
    void professorBaixaOsAgregadosDaEscola() throws Exception {
        mvc.perform(get("/metricas/relatorio.csv").param("recorte", "CENARIO").session(logado("PROFESSOR")))
                .andExpect(status().isOk());
    }

    @Test
    void recortePorSessaoERecusado() throws Exception {
        mvc.perform(get("/metricas/relatorio.csv").param("recorte", "SESSAO").session(logado("CURADOR")))
                .andExpect(status().isBadRequest())
                .andExpect(content().string(containsString("agregado")));
    }

    @Test
    void periodoPelaMetadeERecusado() throws Exception {
        mvc.perform(get("/metricas/relatorio.csv").param("inicio", "2001-06-01").session(logado("CURADOR")))
                .andExpect(status().isBadRequest())
                .andExpect(content().string("Informe o início e o fim do período, ou nenhum dos dois."));
    }

    @Test
    void periodoInvertidoERecusado() throws Exception {
        mvc.perform(get("/metricas/relatorio.pdf")
                        .param("inicio", "2001-06-30")
                        .param("fim", "2001-06-01")
                        .session(logado("CURADOR")))
                .andExpect(status().isBadRequest())
                .andExpect(content().string("O fim do período não pode ser antes do início."));
    }

    @Test
    void recorteDesconhecidoERecusado() throws Exception {
        mvc.perform(get("/metricas/relatorio.csv").param("recorte", "PROFESSOR").session(logado("CURADOR")))
                .andExpect(status().isBadRequest());
    }

    @Test
    void professorNaoBaixaPorTurma() throws Exception {
        mvc.perform(get("/metricas/relatorio.csv").param("turma", "1").session(logado("PROFESSOR")))
                .andExpect(status().isForbidden());
    }

    @Test
    void administradorNaoBaixa() throws Exception {
        mvc.perform(get("/metricas/relatorio.csv").session(logado("ADMINISTRADOR")))
                .andExpect(status().isForbidden());
    }

    /** Pela regra da URL: nada em /metricas abre para o administrador, nem o que ainda não existe. */
    @Test
    void administradorNaoAbreNadaEmMetricas() throws Exception {
        mvc.perform(get("/metricas/qualquer").session(logado("ADMINISTRADOR")))
                .andExpect(status().isForbidden());
        mvc.perform(get("/metricas/qualquer").session(logado("CURADOR")))
                .andExpect(status().isNotFound());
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
