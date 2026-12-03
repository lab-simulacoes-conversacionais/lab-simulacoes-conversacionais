package br.ufg.inf.labsimulacoes;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import jakarta.servlet.Filter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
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
 * RNF-08 (WCAG 2.1 AA) nas telas dos profissionais, sobre o HTML que o servidor entrega: o idioma da página (3.1.1),
 * o título (2.4.2), o link para pular o cabeçalho até o {@code <main id="conteudo">} (2.4.1), um rótulo para cada
 * campo (1.3.1, 3.3.2, 4.1.2), que é um {@code <label for>}, um {@code aria-label}/{@code aria-labelledby} não vazio
 * ou o campo dentro do próprio {@code <label>}, e um nome acessível para cada botão (4.1.2). O contraste das cores fica
 * em {@code ContrasteDasCoresTest}.
 */
@SpringBootTest
@Import(InfraestruturaDeTeste.class)
@Transactional
class AcessibilidadeDasTelasTest {

    private static final Pattern LABEL = Pattern.compile("<label\\b[^>]*>.*?</label>", Pattern.DOTALL);
    private static final Pattern CAMPO = Pattern.compile("<(input|select|textarea)\\b([^>]*)>");
    private static final Pattern ID = Pattern.compile("(?<![\\w-])id=\"([^\"]+)\"");
    private static final Pattern TIPO = Pattern.compile("(?<![\\w-])type=\"([^\"]+)\"");
    private static final Pattern NOME_ARIA = Pattern.compile("aria-label(?:ledby)?=\"\\s*[^\"\\s][^\"]*\"");
    private static final Pattern BOTAO = Pattern.compile("<button\\b([^>]*)>(.*?)</button>", Pattern.DOTALL);
    private static final Pattern ESCONDIDO = Pattern.compile(
            "<svg\\b.*?</svg>|<(span|i)\\b[^>]*aria-hidden=\"true\"[^>]*>.*?</\\1>", Pattern.DOTALL);
    private static final Pattern MAIN_DO_CONTEUDO = Pattern.compile("<main id=\"conteudo\" tabindex=\"-1\"");
    private static final String ID_DO_CONTEUDO = "id=\"conteudo\"";
    private static final List<String> SEM_ROTULO = List.of("hidden", "submit", "button", "reset", "image");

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

    @ParameterizedTest(name = "{0} em {1}")
    @CsvSource({
        "PROFESSOR, /",
        "PROFESSOR, /biblioteca",
        "PROFESSOR, /cenarios",
        "PROFESSOR, /cenarios/novo",
        "PROFESSOR, /sessoes/nova",
        "PROFESSOR, /sessoes/nova?tipo=CONTROLE",
        "PROFESSOR, /metricas",
        "CURADOR, /",
        "CURADOR, /curadoria",
        "CURADOR, /curadoria/sinalizacoes",
        "CURADOR, /auditoria/log",
        "CURADOR, /metricas",
        "ADMINISTRADOR, /",
        "ADMINISTRADOR, /admin/usuarios",
        "ADMINISTRADOR, /admin/usuarios/novo",
        "ADMINISTRADOR, /admin/turmas",
        "ADMINISTRADOR, /admin/turmas/nova",
        "ADMINISTRADOR, /admin/parametros",
        "ADMINISTRADOR, /admin/consumo",
    })
    void telaAtendeAoBasicoDaWcag(String perfil, String caminho) throws Exception {
        String html = mvc.perform(get(caminho).session(logado(perfil)))
                .andReturn().getResponse().getContentAsString();

        assertThat(html).as("a tela abre").contains("</html>");
        assertThat(html).as("idioma da página").contains("<html lang=\"pt-BR\"");
        assertThat(html).as("título da página").containsPattern("<title>[^<\\s][^<]*</title>");
        assertThat(html).as("link para pular o cabeçalho").contains("<a class=\"skip-link\" href=\"#conteudo\">");
        assertThat(ocorrencias(html, ID_DO_CONTEUDO)).as("um só id \"conteudo\"").isEqualTo(1);
        assertThat(html).as("destino do link de pular").containsPattern(MAIN_DO_CONTEUDO);
        assertThat(camposSemRotulo(html)).as("campos sem rótulo").isEmpty();
        assertThat(botoesSemNome(html)).as("botões sem nome acessível").isEmpty();
    }

    /**
     * As telas que só abrem com registros no banco (detalhe da biblioteca, versões, cenário enviado, usuário
     * cadastrado, sessão encerrada, sinalizações recentes e revisão) ficam cobertas pelo template: toda tela com o
     * cabeçalho comum tem um, e só um, {@code <main id="conteudo">}, o destino do link de pular.
     */
    @Test
    void todaTelaComCabecalhoTemODestinoDoLinkDePular() throws Exception {
        List<String> semDestino = new ArrayList<>();
        int telas = 0;
        for (Resource template : new PathMatchingResourcePatternResolver()
                .getResources("classpath:/templates/**/*.html")) {
            String conteudo = template.getContentAsString(StandardCharsets.UTF_8);
            if (!conteudo.contains("fragmentos/base :: topo")) {
                continue;
            }
            telas++;
            if (ocorrencias(conteudo, ID_DO_CONTEUDO) != 1 || !MAIN_DO_CONTEUDO.matcher(conteudo).find()) {
                semDestino.add(template.getFilename());
            }
        }
        assertThat(telas).as("telas com o cabeçalho comum").isGreaterThanOrEqualTo(22);
        assertThat(semDestino).isEmpty();
    }

    /** Os campos fora de um {@code <label>} que não têm {@code <label for>} nem {@code aria-label(ledby)}. */
    private static List<String> camposSemRotulo(String html) {
        String foraDosLabels = LABEL.matcher(html).replaceAll("");
        List<String> semRotulo = new ArrayList<>();
        Matcher campo = CAMPO.matcher(foraDosLabels);
        while (campo.find()) {
            String atributos = campo.group(2);
            Matcher tipo = TIPO.matcher(atributos);
            if (tipo.find() && SEM_ROTULO.contains(tipo.group(1))) {
                continue;
            }
            if (NOME_ARIA.matcher(atributos).find()) {
                continue;
            }
            Matcher id = ID.matcher(atributos);
            if (id.find() && html.contains("for=\"" + id.group(1) + "\"")) {
                continue;
            }
            semRotulo.add(campo.group());
        }
        return semRotulo;
    }

    /** Os botões sem texto lido (fora de ícones e de aria-hidden) e sem {@code aria-label(ledby)}. */
    private static List<String> botoesSemNome(String html) {
        List<String> semNome = new ArrayList<>();
        Matcher botao = BOTAO.matcher(html);
        while (botao.find()) {
            String texto = ESCONDIDO.matcher(botao.group(2)).replaceAll("").replaceAll("<[^>]+>", "").strip();
            if (texto.isEmpty() && !NOME_ARIA.matcher(botao.group(1)).find()) {
                semNome.add(botao.group());
            }
        }
        return semNome;
    }

    private static int ocorrencias(String texto, String trecho) {
        int vezes = 0;
        for (int i = texto.indexOf(trecho); i >= 0; i = texto.indexOf(trecho, i + 1)) {
            vezes++;
        }
        return vezes;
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
