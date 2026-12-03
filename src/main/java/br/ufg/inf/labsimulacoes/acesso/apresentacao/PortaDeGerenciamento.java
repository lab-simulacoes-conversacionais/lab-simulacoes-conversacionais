package br.ufg.inf.labsimulacoes.acesso.apresentacao;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.boot.web.context.WebServerInitializedEvent;
import org.springframework.context.ApplicationListener;
import org.springframework.stereotype.Component;
import org.springframework.security.web.util.matcher.RequestMatcher;

/**
 * A porta em que o Actuator atende quando tem servidor próprio ({@code management.server.port}, nos perfis
 * local e prod). Essa porta nunca é publicada pelos composes: só a rede interna a alcança (issue #120).
 *
 * <p>A porta vem do evento do servidor de gerenciamento, e não da propriedade, porque a propriedade pode ser
 * 0 (porta livre, nos testes). O evento sai no contexto filho do Actuator e chega também a este, que é o pai.
 * Sem servidor próprio, nenhuma requisição é tida como da porta de gerenciamento.
 */
@Component
class PortaDeGerenciamento implements ApplicationListener<WebServerInitializedEvent>, RequestMatcher {

    /** Nome que o Spring Boot dá ao servidor do Actuator quando ele tem porta própria. */
    static final String SERVIDOR_DE_GERENCIAMENTO = "management";

    private static final int SEM_SERVIDOR_PROPRIO = -1;

    private volatile int porta = SEM_SERVIDOR_PROPRIO;

    @Override
    public void onApplicationEvent(WebServerInitializedEvent evento) {
        if (SERVIDOR_DE_GERENCIAMENTO.equals(evento.getApplicationContext().getServerNamespace())) {
            porta = evento.getWebServer().getPort();
        }
    }

    /** A requisição chegou pela porta do servidor de gerenciamento. */
    @Override
    public boolean matches(HttpServletRequest requisicao) {
        int atual = porta;
        return atual != SEM_SERVIDOR_PROPRIO && requisicao.getLocalPort() == atual;
    }
}
