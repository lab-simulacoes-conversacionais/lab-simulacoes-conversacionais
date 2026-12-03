package br.ufg.inf.labsimulacoes.acesso;

import static org.assertj.core.api.Assertions.assertThat;

import br.ufg.inf.labsimulacoes.InfraestruturaDeTeste;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.autoconfigure.actuate.observability.AutoConfigureObservability;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalManagementPort;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;

/**
 * Issue #120: o Actuator atende numa porta própria, como nos perfis local e prod. Pela porta de
 * gerenciamento, o Prometheus lê as métricas sem login; pela porta da aplicação, que é a publicada, nenhum
 * caminho do Actuator responde. Requisições HTTP reais contra os dois servidores Tomcat.
 *
 * <p>Sem {@code @AutoConfigureObservability}, o Spring Boot não cria o registro do Prometheus nos testes, e o
 * endpoint nem existiria. A porta de gerenciamento vem daqui, porque a configuração de teste do perfil local a
 * anula para os outros testes.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(properties = {
    "management.server.port=0",
    "management.endpoints.web.exposure.include=health,prometheus"
})
@AutoConfigureObservability(tracing = false)
@Import(InfraestruturaDeTeste.class)
class ExposicaoDoActuatorTest {

    private final HttpClient cliente = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();

    @LocalServerPort
    private int portaDaAplicacao;

    @LocalManagementPort
    private int portaDeGerenciamento;

    @Test
    void portasSaoDiferentes() {
        assertThat(portaDeGerenciamento).isPositive().isNotEqualTo(portaDaAplicacao);
    }

    @Test
    void prometheusLeAsMetricasSemLoginPelaPortaDeGerenciamento() throws Exception {
        HttpResponse<String> resposta = get(portaDeGerenciamento, "/actuator/prometheus");

        assertThat(resposta.statusCode()).isEqualTo(200);
        assertThat(resposta.headers().firstValue("Content-Type")).hasValueSatisfying(
                tipo -> assertThat(tipo).startsWith("text/plain"));
        assertThat(resposta.body()).contains("# TYPE jvm_memory_used_bytes gauge");
    }

    @Test
    void saudeContinuaSemLoginPelaPortaDeGerenciamento() throws Exception {
        HttpResponse<String> resposta = get(portaDeGerenciamento, "/actuator/health");

        assertThat(resposta.statusCode()).isEqualTo(200);
        assertThat(resposta.body()).contains("\"status\":\"UP\"");
    }

    /** O que não está na lista de exposição continua fechado, mesmo na porta de gerenciamento. */
    @ParameterizedTest
    @ValueSource(strings = {"/actuator/env", "/actuator/beans", "/actuator/metrics", "/actuator/heapdump"})
    void outrosEndpointsNaoRespondemNaPortaDeGerenciamento(String caminho) throws Exception {
        HttpResponse<String> resposta = get(portaDeGerenciamento, caminho);

        assertThat(resposta.statusCode()).isNotEqualTo(200);
    }

    /**
     * A porta da aplicação é a que o compose publica e o Caddy alcança: nenhuma variação de caminho chega às
     * métricas por ela. Sem login, o que não existe cai no login (302) ou é recusado pelo firewall do Spring
     * Security (400).
     */
    @ParameterizedTest
    @ValueSource(strings = {
        "/actuator/prometheus",
        "/actuator/prometheus/",
        "/actuator//prometheus",
        "/ACTUATOR/prometheus",
        "/actuator/health/..%2fprometheus",
        "/actuator/health",
        "/actuator"
    })
    void portaDaAplicacaoNaoServeOActuator(String caminho) throws Exception {
        HttpResponse<String> resposta = get(portaDaAplicacao, caminho);

        assertThat(resposta.statusCode()).isNotEqualTo(200);
        assertThat(resposta.body()).doesNotContain("# TYPE").doesNotContain("\"status\":\"UP\"");
    }

    private HttpResponse<String> get(int porta, String caminho) throws IOException, InterruptedException {
        var requisicao = HttpRequest.newBuilder(URI.create("http://localhost:" + porta + caminho)).GET().build();
        return cliente.send(requisicao, BodyHandlers.ofString());
    }
}
