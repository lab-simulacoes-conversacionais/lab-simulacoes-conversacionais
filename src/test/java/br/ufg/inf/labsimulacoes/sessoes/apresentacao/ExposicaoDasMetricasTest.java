package br.ufg.inf.labsimulacoes.sessoes.apresentacao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

import br.ufg.inf.labsimulacoes.InfraestruturaDeTeste;
import br.ufg.inf.labsimulacoes.acesso.aplicacao.CadastroDeUsuarios;
import br.ufg.inf.labsimulacoes.acesso.dominio.Perfil;
import br.ufg.inf.labsimulacoes.ia.ResultadoDaModeracao;
import br.ufg.inf.labsimulacoes.ia.dominio.Geracao;
import br.ufg.inf.labsimulacoes.ia.dominio.ProvedorDeIa;
import br.ufg.inf.labsimulacoes.ia.dominio.UsoDoModelo;
import br.ufg.inf.labsimulacoes.sessoes.DadosDeSessao;
import br.ufg.inf.labsimulacoes.sessoes.aplicacao.InicioDeSessao;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse.BodyHandlers;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.actuate.observability.AutoConfigureObservability;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalManagementPort;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * RNF-01, issue #120: depois de uma conversa de verdade pela tela, nada de quem participou nem do que foi dito aparece
 * no {@code /actuator/prometheus}. A professora, a turma e a pergunta levam marcadores únicos, sem dado pessoal, e a
 * saída inteira é conferida. Nas métricas do sistema ({@code lab_*} e {@code simulacao_*}), nenhum rótulo é de pessoa,
 * sessão, turma ou texto; nas de bibliotecas, como {@code jvm_*} (rótulo {@code id} da área de memória) e
 * {@code hikaricp_*} ({@code pool}), os rótulos são da biblioteca. Em toda a saída, nenhum valor de rótulo só com
 * dígitos, que seria um id, fora o {@code status} HTTP, o limite {@code le} do histograma e a posição e o tamanho da
 * cadeia de filtros do Spring Security.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(properties = {
    "management.server.port=0",
    "management.endpoints.web.exposure.include=health,prometheus"
})
@AutoConfigureObservability(tracing = false)
@Import(InfraestruturaDeTeste.class)
class ExposicaoDasMetricasTest {

    private static final String SENHA = "uma senha de teste";
    private static final Set<String> ROTULOS_PROIBIDOS = Set.of(
            "sessao", "sessao_id", "sessaoId", "professor", "usuario", "turma", "email", "pergunta", "texto", "id");
    /**
     * Os rótulos cujo valor é um número que não é id: o status HTTP, o limite do histograma e, nas métricas do Spring
     * Security, a posição de cada filtro na cadeia e o tamanho dela.
     */
    private static final Set<String> ROTULOS_NUMERICOS =
            Set.of("status", "le", "spring_security_filterchain_position", "spring_security_filterchain_size");
    private static final Pattern LINHA = Pattern.compile("^([a-zA-Z_:][a-zA-Z0-9_:]*)(?:\\{(.*)})?\\s");
    private static final Pattern ROTULO = Pattern.compile("([a-zA-Z_][a-zA-Z0-9_]*)=\"((?:[^\"\\\\]|\\\\.)*)\"");

    @LocalServerPort
    private int porta;

    @LocalManagementPort
    private int portaDeGerenciamento;

    /** O provedor é simulado; o adaptador de IA é o real, com as métricas lab_ia_* e simulacao_ia_erros. */
    @MockitoBean
    private ProvedorDeIa provedor;

    @Autowired
    private CadastroDeUsuarios cadastro;

    @Autowired
    private InicioDeSessao inicio;

    @Autowired
    private JdbcTemplate jdbc;

    @AfterEach
    void sair() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void metricasNaoTrazemPessoasNemTextos() throws Exception {
        String marca = semDigitos(UUID.randomUUID().toString().replace("-", ""));
        String email = "rnf01-" + marca + "@escola.test";
        String rotulo = "turma-" + marca;
        String pergunta = "pergunta-" + marca;
        String resposta = "resposta-" + marca + ".";
        cadastro.cadastrar("Professora " + marca, email, SENHA, Set.of(Perfil.PROFESSOR));
        var dados = new DadosDeSessao(jdbc);
        long turma = dados.turma();
        jdbc.update("UPDATE turma SET rotulo = ? WHERE id = ?", rotulo, turma);
        long cenario = dados.cenarioAprovado(dados.idDe(dados.usuario("PROFESSOR")), dados.idDe(dados.usuario("CURADOR")))
                .cenarioId();
        SecurityContextHolder.getContext().setAuthentication(new TestingAuthenticationToken(email, null, "ROLE_PROFESSOR"));
        long sessao = inicio.iniciar(turma, cenario).id();
        SecurityContextHolder.clearContext();
        when(provedor.nome()).thenReturn("openai");
        when(provedor.moderar(anyString())).thenReturn(ResultadoDaModeracao.aprovado());
        when(provedor.conversar(any(), any())).thenAnswer(chamada -> {
            chamada.<Consumer<String>>getArgument(1).accept(resposta);
            return new Geracao<>(resposta, "modelo-de-teste", Map.of(), new UsoDoModelo(100, 20));
        });
        var navegador = new Navegador(porta);
        navegador.entrar(email, SENHA);
        var enviada = navegador.perguntar(sessao, pergunta);
        assertThat(enviada.statusCode()).as("a pergunta foi aceita: %s", enviada.body()).isEqualTo(200);
        assertThat(navegador.resposta(sessao).body()).contains("event:trecho");

        String saida = prometheus();

        // As métricas do #120 estão lá, com o limite de 3 s do RNF-03, e a conversa foi medida.
        assertThat(saida).contains("simulacao_primeira_frase_seconds_bucket{le=\"3.0\"}")
                .contains("simulacao_ia_erros_total{motivo=\"provedor\",operacao=\"fala\"}")
                .containsPattern("(?m)^lab_ia_tokens_total[{]")
                .containsPattern("(?m)^simulacao_primeira_frase_seconds_count [1-9]");
        // Nada de quem participou nem do que foi dito, em lugar nenhum da saída.
        assertThat(saida).doesNotContain(marca).doesNotContain(email).doesNotContain(rotulo)
                .doesNotContain(pergunta).doesNotContain(resposta);
        assertThat(rotulosProibidosNasMetricasDoSistema(saida)).isEmpty();
        assertThat(valoresSoComDigitos(saida)).isEmpty();
    }

    /**
     * Troca cada dígito do hexadecimal por uma letra de g a p. A pergunta passa pelo bloqueio de dados pessoais
     * (RN-13), e uma sequência de dígitos da marca pode parecer um telefone ou um CPF: em cerca de 4% das vezes, a
     * pergunta era recusada e o canal só trazia o {@code fim} (issue #158).
     */
    private static String semDigitos(String hexadecimal) {
        StringBuilder marca = new StringBuilder(hexadecimal.length());
        for (char c : hexadecimal.toCharArray()) {
            marca.append(Character.isDigit(c) ? (char) ('g' + (c - '0')) : c);
        }
        return marca.toString();
    }

    private String prometheus() throws Exception {
        var requisicao = HttpRequest.newBuilder(
                URI.create("http://localhost:" + portaDeGerenciamento + "/actuator/prometheus")).GET().build();
        var resposta = HttpClient.newHttpClient().send(requisicao, BodyHandlers.ofString());
        assertThat(resposta.statusCode()).isEqualTo(200);
        return resposta.body();
    }

    /** As linhas lab_* e simulacao_* com um rótulo de pessoa, sessão, turma ou texto. */
    private static List<String> rotulosProibidosNasMetricasDoSistema(String saida) {
        List<String> achados = new ArrayList<>();
        for (String linha : saida.split("\n")) {
            Matcher metrica = LINHA.matcher(linha);
            if (linha.startsWith("#") || !metrica.find() || metrica.group(2) == null) {
                continue;
            }
            String nome = metrica.group(1);
            if (!nome.startsWith("lab_") && !nome.startsWith("simulacao_")) {
                continue;
            }
            Matcher rotulo = ROTULO.matcher(metrica.group(2));
            while (rotulo.find()) {
                if (ROTULOS_PROIBIDOS.contains(rotulo.group(1))) {
                    achados.add(nome + " " + rotulo.group(1));
                }
            }
        }
        return achados;
    }

    /** Em toda a saída, os rótulos cujo valor só tem dígitos, fora status e le. */
    private static List<String> valoresSoComDigitos(String saida) {
        List<String> achados = new ArrayList<>();
        for (String linha : saida.split("\n")) {
            Matcher metrica = LINHA.matcher(linha);
            if (linha.startsWith("#") || !metrica.find() || metrica.group(2) == null) {
                continue;
            }
            Matcher rotulo = ROTULO.matcher(metrica.group(2));
            while (rotulo.find()) {
                if (rotulo.group(2).matches("\\d+") && !ROTULOS_NUMERICOS.contains(rotulo.group(1))) {
                    achados.add(metrica.group(1) + " " + rotulo.group(1) + "=" + rotulo.group(2));
                }
            }
        }
        return achados;
    }
}
