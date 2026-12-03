package br.ufg.inf.labsimulacoes.acesso;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import br.ufg.inf.labsimulacoes.InfraestruturaDeTeste;
import jakarta.servlet.Filter;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.autoconfigure.actuate.observability.AutoConfigureObservability;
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
 * Issue #120: sem porta de gerenciamento, como ao rodar fora do Docker, o Actuator divide a porta da
 * aplicação. Mesmo assim, só o health responde; as métricas ficam recusadas, com login de qualquer perfil.
 * O perfil local, que os testes usam, já expõe health e prometheus. Por MockMvc com a segurança real.
 *
 * <p>Sem {@code @AutoConfigureObservability}, o Spring Boot não cria o registro do Prometheus nos testes, e o
 * endpoint nem existiria.
 */
@SpringBootTest
@AutoConfigureObservability(tracing = false)
@Import(InfraestruturaDeTeste.class)
@Transactional
class ActuatorNaPortaDaAplicacaoTest {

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
    void saudeContinuaSemLogin() throws Exception {
        mvc.perform(get("/actuator/health")).andExpect(status().isOk());
    }

    @ParameterizedTest
    @ValueSource(strings = {"ADMINISTRADOR", "CURADOR", "PROFESSOR"})
    void metricasSaoRecusadasMesmoComLogin(String perfil) throws Exception {
        mvc.perform(get("/actuator/prometheus").session(logado(perfil))).andExpect(status().isForbidden());
    }

    @Test
    void metricasSemLoginLevamAoLogin() throws Exception {
        mvc.perform(get("/actuator/prometheus")).andExpect(status().is3xxRedirection());
    }

    /** Um usuário ativo com o perfil, gravado no banco, porque a sincronização de perfis o relê a cada requisição. */
    private MockHttpSession logado(String perfil) {
        String email = UUID.randomUUID() + "@escola.test";
        long id = jdbc.queryForObject(
                "INSERT INTO usuario (nome, email, senha_hash) VALUES ('Nome', ?, 'hash') RETURNING id", Long.class, email);
        jdbc.update("INSERT INTO usuario_perfil (usuario_id, perfil) VALUES (?, ?)", id, perfil);
        var autenticacao = UsernamePasswordAuthenticationToken.authenticated(
                email, null, List.of(new SimpleGrantedAuthority("ROLE_" + perfil)));
        var sessao = new MockHttpSession();
        sessao.setAttribute(
                HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY, new SecurityContextImpl(autenticacao));
        return sessao;
    }
}
