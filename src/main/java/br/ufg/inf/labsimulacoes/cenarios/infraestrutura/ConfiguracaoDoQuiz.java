package br.ufg.inf.labsimulacoes.cenarios.infraestrutura;

import br.ufg.inf.labsimulacoes.cenarios.dominio.ExigenciaDoQuiz;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Se o quiz é exigido no envio à curadoria e na aprovação (RF-27, RN-26), lido da configuração. Fica
 * desligado até o autor ter a tela para cadastrar o quiz.
 */
@Configuration(proxyBeanMethods = false)
class ConfiguracaoDoQuiz {

    @Bean
    ExigenciaDoQuiz exigenciaDoQuiz(@Value("${cenarios.quiz.obrigatorio}") boolean obrigatorio) {
        return ExigenciaDoQuiz.de(obrigatorio);
    }
}
