package br.ufg.inf.labsimulacoes.acesso.apresentacao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;
import org.springframework.boot.web.context.WebServerApplicationContext;
import org.springframework.boot.web.context.WebServerInitializedEvent;
import org.springframework.boot.web.server.WebServer;
import org.springframework.mock.web.MockHttpServletRequest;

/** Só a requisição que chega pela porta do servidor de gerenciamento é tida como dele (issue #120). */
class PortaDeGerenciamentoTest {

    private static final int APLICACAO = 8080;
    private static final int GERENCIAMENTO = 8081;

    private final PortaDeGerenciamento porta = new PortaDeGerenciamento();

    @Test
    void semServidorProprioNenhumaPortaEhDeGerenciamento() {
        assertThat(porta.matches(naPorta(APLICACAO))).isFalse();
        assertThat(porta.matches(naPorta(GERENCIAMENTO))).isFalse();
    }

    @Test
    void comServidorProprioSoAPortaDeleCasa() {
        porta.onApplicationEvent(servidorIniciado(PortaDeGerenciamento.SERVIDOR_DE_GERENCIAMENTO, GERENCIAMENTO));

        assertThat(porta.matches(naPorta(GERENCIAMENTO))).isTrue();
        assertThat(porta.matches(naPorta(APLICACAO))).isFalse();
    }

    /** O servidor da aplicação, sem nome, não muda a porta já conhecida, venha antes ou depois. */
    @Test
    void servidorDaAplicacaoNaoContaComoGerenciamento() {
        porta.onApplicationEvent(servidorIniciado(null, APLICACAO));
        assertThat(porta.matches(naPorta(APLICACAO))).isFalse();

        porta.onApplicationEvent(servidorIniciado(PortaDeGerenciamento.SERVIDOR_DE_GERENCIAMENTO, GERENCIAMENTO));
        porta.onApplicationEvent(servidorIniciado(null, APLICACAO));

        assertThat(porta.matches(naPorta(GERENCIAMENTO))).isTrue();
        assertThat(porta.matches(naPorta(APLICACAO))).isFalse();
    }

    private static MockHttpServletRequest naPorta(int numero) {
        var requisicao = new MockHttpServletRequest("GET", "/actuator/prometheus");
        requisicao.setLocalPort(numero);
        return requisicao;
    }

    private static WebServerInitializedEvent servidorIniciado(String nome, int numero) {
        WebServer servidor = mock(WebServer.class);
        when(servidor.getPort()).thenReturn(numero);
        WebServerApplicationContext contexto = mock(WebServerApplicationContext.class);
        when(contexto.getServerNamespace()).thenReturn(nome);
        WebServerInitializedEvent evento = mock(WebServerInitializedEvent.class);
        when(evento.getApplicationContext()).thenReturn(contexto);
        when(evento.getWebServer()).thenReturn(servidor);
        return evento;
    }
}
