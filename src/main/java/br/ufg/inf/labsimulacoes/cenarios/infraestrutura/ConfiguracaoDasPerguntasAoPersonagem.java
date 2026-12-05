package br.ufg.inf.labsimulacoes.cenarios.infraestrutura;

import br.ufg.inf.labsimulacoes.cenarios.dominio.LimiteDePerguntasPorHora;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Limite de perguntas ao personagem por usuário, lido da configuração (RN-38). */
@Configuration(proxyBeanMethods = false)
class ConfiguracaoDasPerguntasAoPersonagem {

    @Bean
    LimiteDePerguntasPorHora limiteDePerguntasPorHora(
            @Value("${cenarios.perguntas-ao-personagem.por-janela}") int perguntasPorJanela,
            @Value("${cenarios.perguntas-ao-personagem.janela}") Duration janela) {
        return new LimiteDePerguntasPorHora(perguntasPorJanela, janela);
    }
}
