package br.ufg.inf.labsimulacoes.metricas.aplicacao;

import br.ufg.inf.labsimulacoes.eventos.QuizRegistrado;
import br.ufg.inf.labsimulacoes.metricas.dominio.QuizDaSessao;
import br.ufg.inf.labsimulacoes.metricas.dominio.QuizzesMedidos;
import br.ufg.inf.labsimulacoes.metricas.dominio.RegistroDoQuiz;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

/**
 * Recebe o resultado do quiz de cada sessão, de simulação ou de controle (RF-28, RF-30), para o desempenho no quiz
 * e a comparação com a aula expositiva (RF-31, RN-30). Métricas não depende de Sessões: o resultado chega pelo
 * evento, só com números, e o acerto de cada questão já vem contado, porque só Sessões sabe a alternativa correta.
 *
 * <p>Guarda só a soma das questões aplicadas: é o que o desempenho usa (Σ acertos ÷ Σ respostas). O tipo, a versão e
 * a turma vêm da sessão em {@code metrica_sessao}, quando ela é encerrada.
 *
 * <p>Roda depois da transação do registro, em outra transação. Se a gravação falhar, o evento continua pendente no
 * registro de publicação e é reprocessado quando a aplicação reiniciar.
 */
@Component
class OuvinteDoQuiz {

    private final QuizzesMedidos quizzes;

    OuvinteDoQuiz(QuizzesMedidos quizzes) {
        this.quizzes = quizzes;
    }

    @ApplicationModuleListener
    void quizRegistrado(QuizRegistrado evento) {
        quizzes.gravar(new RegistroDoQuiz(evento.sessaoId(), somado(evento), evento.registradoEm()));
    }

    static QuizDaSessao somado(QuizRegistrado evento) {
        int respostas = 0;
        int acertos = 0;
        for (QuizRegistrado.Questao questao : evento.questoes()) {
            respostas = Math.addExact(respostas, questao.respostas());
            acertos = Math.addExact(acertos, questao.acertos());
        }
        return new QuizDaSessao(evento.presentes(), evento.questoes().size(), respostas, acertos);
    }
}
