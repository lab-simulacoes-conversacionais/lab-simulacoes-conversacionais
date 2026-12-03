package br.ufg.inf.labsimulacoes;

import static org.assertj.core.api.Assertions.assertThat;

import br.ufg.inf.labsimulacoes.ia.aplicacao.ChamadasAoProvedor;
import br.ufg.inf.labsimulacoes.sessoes.aplicacao.PrimeiraFraseNaTela;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * O dashboard do Grafana (issue #121) sobe pronto pelo provisionamento: este teste pega, antes do compose, um JSON
 * quebrado, um painel ligado a outra fonte de dados e uma consulta a uma métrica que a aplicação não publica (por
 * exemplo, depois de renomear o Timer ou o Counter no código).
 */
class DashboardDoGrafanaTest {

    private static final Path PROVISIONAMENTO = Path.of("infra", "grafana", "provisioning");
    private static final Pattern METRICA = Pattern.compile("\\b(simulacao_[a-z_]+|lab_[a-z_]+)");

    private static JsonNode dashboard;
    private static List<JsonNode> paineis;

    @BeforeAll
    static void lerDashboard() throws IOException {
        dashboard = new ObjectMapper().readTree(PROVISIONAMENTO.resolve("dashboards/conversa.json").toFile());
        paineis = new ArrayList<>();
        dashboard.path("panels").forEach(paineis::add);
    }

    @Test
    void todoPainelUsaAFonteDeDadosProvisionada() throws IOException {
        String fonte = Files.readString(PROVISIONAMENTO.resolve("datasources/prometheus.yml"));
        assertThat(fonte).contains("uid: prometheus", "url: http://prometheus:9090");

        assertThat(paineis).isNotEmpty().allSatisfy(painel -> {
            assertThat(painel.at("/datasource/uid").asText()).isEqualTo("prometheus");
            assertThat(painel.path("targets")).isNotEmpty()
                    .allSatisfy(alvo -> assertThat(alvo.at("/datasource/uid").asText()).isEqualTo("prometheus"));
        });
    }

    @Test
    void consultasUsamSoAsMetricasQueAAplicacaoPublica() {
        String primeiraFrase = prometheus(PrimeiraFraseNaTela.METRICA) + "_seconds";
        String erros = prometheus(ChamadasAoProvedor.ERROS) + "_total";
        Set<String> publicadas = Set.of(primeiraFrase + "_bucket", primeiraFrase + "_count", erros);

        Set<String> usadas = new TreeSet<>();
        for (String expressao : expressoes()) {
            Matcher m = METRICA.matcher(expressao);
            while (m.find()) {
                usadas.add(m.group(1));
            }
        }
        assertThat(publicadas).containsAll(usadas);
        assertThat(usadas).containsExactlyInAnyOrderElementsOf(publicadas);
    }

    @Test
    void latenciaTemP50P95EALinhaDaMetaDeTresSegundos() {
        JsonNode latencia = painel("Latência da primeira frase (p50 e p95)");
        List<String> consultas = new ArrayList<>();
        latencia.path("targets").forEach(alvo -> consultas.add(alvo.path("expr").asText()));
        assertThat(consultas).anyMatch(c -> c.startsWith("histogram_quantile(0.50,"))
                .anyMatch(c -> c.startsWith("histogram_quantile(0.95,"));

        JsonNode padroes = latencia.at("/fieldConfig/defaults");
        assertThat(padroes.path("unit").asText()).isEqualTo("s");
        assertThat(padroes.at("/custom/thresholdsStyle/mode").asText()).isIn("line", "dashed");
        List<Double> limites = new ArrayList<>();
        padroes.at("/thresholds/steps").forEach(passo -> limites.add(passo.path("value").asDouble(Double.NaN)));
        assertThat(limites).contains(3.0);
    }

    @Test
    void temErrosDaIaERespostasPorMinutoEAFracaoDentroDaMeta() {
        assertThat(painel("Erros da IA por minuto").at("/targets/0/expr").asText()).contains("rate(", "[5m]", "* 60");
        assertThat(painel("Respostas por minuto (tráfego)").at("/targets/0/expr").asText()).contains("* 60");
        // O bucket de 3 s do RNF-03 (PrimeiraFraseNaTela.LIMITES), como o Prometheus o escreve.
        assertThat(painel("Primeiras frases em até 3 s").at("/targets/0/expr").asText()).contains("le=\"3.0\"");
    }

    @Test
    void oComposeMontaOProvisionamentoEAbreODashboardNoInicio() throws IOException {
        String compose = Files.readString(Path.of("docker-compose.yml"));
        assertThat(compose)
                .contains("./infra/grafana/provisioning:/etc/grafana/provisioning:ro")
                .contains("GF_DASHBOARDS_DEFAULT_HOME_DASHBOARD_PATH: /etc/grafana/provisioning/dashboards/conversa.json")
                .contains("\"127.0.0.1:${GRAFANA_PORT:-3000}:3000\"");
        assertThat(dashboard.path("uid").asText()).isEqualTo("laboratorio-conversa");
    }

    private static String prometheus(String nomeNoMicrometer) {
        return nomeNoMicrometer.replace('.', '_');
    }

    private static List<String> expressoes() {
        List<String> todas = new ArrayList<>();
        paineis.forEach(painel -> painel.path("targets").forEach(alvo -> todas.add(alvo.path("expr").asText())));
        return todas;
    }

    private static JsonNode painel(String titulo) {
        return paineis.stream()
                .filter(painel -> titulo.equals(painel.path("title").asText()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Falta o painel " + titulo));
    }
}
