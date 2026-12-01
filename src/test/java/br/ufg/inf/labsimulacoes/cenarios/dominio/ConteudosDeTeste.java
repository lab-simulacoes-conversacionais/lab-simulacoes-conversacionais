package br.ufg.inf.labsimulacoes.cenarios.dominio;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** Conteúdo que atende ao RN-02, ao RN-03 e ao RN-26, para os testes tirarem só o campo que interessa. */
public final class ConteudosDeTeste {

    public static final RoteiroDoCenario ROTEIRO = new RoteiroDoCenario(
            "Santos Dumont",
            "Responder em primeira pessoa como o inventor",
            "Paris, 1906, dias depois do voo do 14-bis",
            List.of("Explicar por que o voo por meios próprios foi importante"),
            List.of("Política partidária"),
            List.of("Museu Aeroespacial"),
            List.of("Por que o 14-bis foi tão importante?"));

    public static final VinculoCurricular CURRICULO =
            new VinculoCurricular("História", "EF", 8, List.of("EF08HI03"));

    /** O mínimo do RN-26: três questões, todas ligadas à habilidade de {@link #CURRICULO}. */
    public static final QuizDoCenario QUIZ = new QuizDoCenario(List.of(
            questao("Em que ano foi o voo do 14-bis?", "1906", "1890", "1920", "1945"),
            questao("Onde foi o voo do 14-bis?", "Paris", "Rio de Janeiro", "Londres", "Nova York"),
            questao("O que o 14-bis tinha de novo?", "Decolava por meios próprios", "Usava hélio",
                    "Era lançado por catapulta", "Não tinha motor")));

    /** Checklist inteiro e o mínimo de perguntas de teste: o que a aprovação exige (RN-06). */
    public static final ConferenciaDaCuradoria CONFERIDA = new ConferenciaDaCuradoria(
            Set.of(ItemDoChecklist.values()), PerguntasDeTeste.MINIMO_PARA_APROVAR);

    private ConteudosDeTeste() {}

    public static ConteudoDoCenario completo() {
        return new ConteudoDoCenario("O voo do 14-bis", ROTEIRO, CURRICULO, "13 a 14 anos", 20, QUIZ);
    }

    public static ConteudoDoCenario soComTitulo() {
        return new ConteudoDoCenario("O voo do 14-bis", null, null, null, null);
    }

    /** Questão ligada à habilidade de {@link #CURRICULO}, com a correta na primeira alternativa. */
    public static QuestaoDoQuiz questao(String enunciado, String correta, String... erradas) {
        var alternativas = new ArrayList<String>();
        alternativas.add(correta);
        alternativas.addAll(List.of(erradas));
        return new QuestaoDoQuiz(enunciado, "EF08HI03", alternativas, 0);
    }

    /** O mesmo {@link #QUIZ}, com as questões ligadas a outra habilidade, para cenários de outro currículo. */
    public static QuizDoCenario quizDa(String habilidade) {
        return new QuizDoCenario(QUIZ.questoes().stream()
                .map(q -> new QuestaoDoQuiz(q.enunciado(), habilidade, q.alternativas(), q.correta()))
                .toList());
    }
}
