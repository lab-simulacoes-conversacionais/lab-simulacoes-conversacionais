package br.ufg.inf.labsimulacoes.cenarios.dominio;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Quiz aplicado depois da simulação (RF-27, RN-26). Faz parte da versão do cenário: é revisado e
 * aprovado com ela e, como ela, não muda depois de aprovado (RN-08).
 *
 * <p>O rascunho aceita o quiz incompleto, com menos de {@value #MINIMO_DE_QUESTOES} questões ou com
 * questões ligadas a habilidades que saíram do cenário; isso conta como pendência no envio à curadoria.
 * O máximo de {@value #MAXIMO_DE_QUESTOES} vale desde o rascunho, como a duração do cenário (RN-17).
 *
 * <p>O quiz sugerido pela IA fica marcado para o curador conferir os fatos com as fontes (RN-04), como o
 * cenário sugerido. A marca é do quiz, e não do cenário: um cenário criado do zero pode ter o quiz
 * sugerido. Ela continua quando o autor ajusta as questões e nas versões novas, e sai quando o quiz fica
 * vazio.
 *
 * @param questoes na ordem em que são projetadas
 * @param sugeridoPorIa RN-04: o curador confere os fatos do quiz sugerido pela IA com as fontes
 * @param sugestaoDaIa metadados da geração que sugeriu o quiz (RNF-10); {@code null} se ele foi escrito
 *     pelo autor ou se os metadados já foram apagados pela retenção, o que não tira a marca
 */
public record QuizDoCenario(List<QuestaoDoQuiz> questoes, boolean sugeridoPorIa, Long sugestaoDaIa) {

    public static final int MINIMO_DE_QUESTOES = 3;
    public static final int MAXIMO_DE_QUESTOES = 10;

    public QuizDoCenario {
        questoes = questoes == null ? List.of() : List.copyOf(questoes);
        if (questoes.size() > MAXIMO_DE_QUESTOES) {
            throw new IllegalArgumentException(
                    "O quiz pode ter no máximo " + MAXIMO_DE_QUESTOES + " questões, e tem " + questoes.size());
        }
        if (sugestaoDaIa != null && !sugeridoPorIa) {
            throw new IllegalArgumentException("Um quiz com metadados de geração precisa da marca de sugerido por IA");
        }
        if (sugeridoPorIa && questoes.isEmpty()) {
            throw new IllegalArgumentException("Um quiz sem questões não tem o que o curador conferir");
        }
    }

    /** Quiz escrito pelo autor, sem a marca da IA. */
    public QuizDoCenario(List<QuestaoDoQuiz> questoes) {
        this(questoes, false, null);
    }

    public static QuizDoCenario vazio() {
        return new QuizDoCenario(List.of());
    }

    /**
     * RN-26 e RN-04: aproveita do que a IA sugeriu só as questões no formato do quiz, na ordem em que vieram,
     * e marca o quiz para o curador conferir os fatos. Fica de fora a questão sem enunciado, sem quatro
     * alternativas diferentes, sem a correta, com uma habilidade que não é do cenário ou com o enunciado
     * repetido; e o que passar de {@value #MAXIMO_DE_QUESTOES}. Corrigir a questão seria inventar o que a IA
     * não disse.
     *
     * @param habilidadesDoCenario códigos BNCC do cenário, os únicos que as questões podem avaliar
     * @param geracao metadados da geração (RNF-10)
     * @throws QuizSugeridoInvalido se sobrarem menos de {@value #MINIMO_DE_QUESTOES} questões
     */
    public static QuizDoCenario sugeridoPelaIa(
            List<QuestaoSugeridaPelaIa> sugeridas, Collection<String> habilidadesDoCenario, long geracao) {
        Set<String> enunciados = new HashSet<>();
        List<QuestaoDoQuiz> aproveitadas = new ArrayList<>();
        for (QuestaoSugeridaPelaIa sugerida : sugeridas == null ? List.<QuestaoSugeridaPelaIa>of() : sugeridas) {
            if (aproveitadas.size() == MAXIMO_DE_QUESTOES) {
                break;
            }
            sugerida.noFormatoDoQuiz()
                    .filter(questao -> habilidadesDoCenario.contains(questao.habilidade()))
                    .filter(questao -> enunciados.add(questao.enunciado().toLowerCase(Locale.ROOT)))
                    .ifPresent(aproveitadas::add);
        }
        if (aproveitadas.size() < MINIMO_DE_QUESTOES) {
            throw new QuizSugeridoInvalido(aproveitadas.size());
        }
        return new QuizDoCenario(aproveitadas, true, geracao);
    }

    /**
     * RN-04: o quiz que o autor salva vem do formulário, sem a marca. Se ele já era o sugerido pela IA, a
     * marca continua, mesmo com as questões ajustadas; se o autor apagou as questões, ela sai.
     */
    QuizDoCenario mantendoMarcaDe(QuizDoCenario anterior) {
        if (sugeridoPorIa || questoes.isEmpty() || !anterior.sugeridoPorIa()) {
            return this;
        }
        return new QuizDoCenario(questoes, true, anterior.sugestaoDaIa());
    }

    public boolean temQuestoes() {
        return !questoes.isEmpty();
    }

    /** As habilidades avaliadas, sem repetição, na ordem das questões. */
    public List<String> habilidades() {
        return questoes.stream().map(QuestaoDoQuiz::habilidade).distinct().toList();
    }

    boolean temQuestoesSuficientes() {
        return questoes.size() >= MINIMO_DE_QUESTOES;
    }

    /** RN-26: cada questão avalia uma das habilidades da BNCC do cenário. */
    boolean avaliaSo(Collection<String> habilidadesDoCenario) {
        return habilidadesDoCenario.containsAll(habilidades());
    }
}
