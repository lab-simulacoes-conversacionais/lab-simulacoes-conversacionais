package br.ufg.inf.labsimulacoes.cenarios.aplicacao;

import br.ufg.inf.labsimulacoes.cenarios.dominio.ConteudoDoCenario;
import br.ufg.inf.labsimulacoes.cenarios.dominio.QuestaoSugeridaPelaIa;
import br.ufg.inf.labsimulacoes.cenarios.dominio.QuizDoCenario;
import br.ufg.inf.labsimulacoes.cenarios.dominio.RoteiroDoCenario;
import br.ufg.inf.labsimulacoes.ia.PedidoDeQuiz;
import br.ufg.inf.labsimulacoes.ia.SugestaoDeQuiz;
import java.util.List;

/**
 * Tradução entre o rascunho do cenário e a porta do adaptador de IA na sugestão de quiz (RF-27), usada pela
 * sugestão sob demanda e pela sugestão de cenário.
 */
final class QuizDaIa {

    private QuizDaIa() {}

    /** O que vai à IA: o rascunho como está, com as habilidades que as questões podem avaliar. */
    static PedidoDeQuiz pedidoDo(ConteudoDoCenario conteudo) {
        RoteiroDoCenario roteiro = conteudo.roteiro();
        return new PedidoDeQuiz(
                conteudo.titulo(),
                roteiro.personagem(),
                roteiro.contexto(),
                conteudo.curriculo().componente(),
                conteudo.curriculo().ano(),
                roteiro.objetivos(),
                conteudo.curriculo().habilidades(),
                roteiro.fontes());
    }


    /**
     * RN-26 e RN-04: o quiz com as questões da IA que estiverem no formato e avaliarem as habilidades do
     * conteúdo, marcado com os metadados da geração.
     *
     * @throws br.ufg.inf.labsimulacoes.cenarios.dominio.QuizSugeridoInvalido se sobrarem menos de 3
     */
    static QuizDoCenario quizDa(SugestaoDeQuiz sugestao, ConteudoDoCenario conteudo) {
        List<QuestaoSugeridaPelaIa> questoes = sugestao.quiz().questoes().stream()
                .map(q -> new QuestaoSugeridaPelaIa(q.enunciado(), q.habilidade(), q.alternativas(), q.correta()))
                .toList();
        return QuizDoCenario.sugeridoPelaIa(questoes, conteudo.curriculo().habilidades(), sugestao.metadadosId());
    }
}
