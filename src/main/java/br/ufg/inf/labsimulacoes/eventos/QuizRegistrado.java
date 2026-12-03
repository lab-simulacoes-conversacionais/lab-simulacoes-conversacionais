package br.ufg.inf.labsimulacoes.eventos;

import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;

/**
 * O professor registrou, ou corrigiu, o resultado do quiz de uma sessão (RF-28, RN-27). Publicado por Sessões na
 * mesma transação que grava o resultado, em qualquer estado da sessão, inclusive antes do encerramento, porque a
 * contagem de papéis ou cartões pode terminar depois da aula. Vale para a simulação e para a sessão de controle
 * (RF-30), que aplica o mesmo quiz.
 *
 * <p>É um retrato completo do resultado gravado: a correção publica um retrato novo, que substitui o anterior
 * inteiro, mesmo que os números diminuam. O {@code registradoEm} cresce a cada registro da mesma sessão e decide qual
 * retrato vale quando dois chegam fora de ordem.
 *
 * <p>Quem sabe qual alternativa é a correta é Sessões, pela versão aprovada do cenário: o evento leva só quantos
 * acertaram cada questão, nunca a alternativa. Só ids, números, datas e o tipo; sem nenhum texto (RNF-01), sem
 * estudante (RN-27) e sem o professor (RN-31).
 *
 * <p>Quem escuta: o módulo Métricas (RF-31), que guarda o desempenho no quiz em {@code metrica_quiz}.
 *
 * @param tipo simulação ou controle (RF-30)
 * @param presentes os estudantes presentes na aplicação
 * @param questoes as questões aplicadas, sem repetir; a que não foi aplicada fica de fora
 * @param registradoEm o momento do registro, maior que o do registro anterior da mesma sessão
 */
public record QuizRegistrado(
        long sessaoId,
        long versaoId,
        long turmaId,
        SessaoEncerrada.Tipo tipo,
        int presentes,
        List<Questao> questoes,
        Instant registradoEm) {

    /**
     * O resultado de uma questão aplicada.
     *
     * @param questao a posição da questão no quiz da versão, a partir de 1; a versão aprovada não muda (RN-08), então
     *     a posição identifica a questão
     * @param respostas quantos responderam a questão
     * @param acertos quantos escolheram a alternativa correta
     */
    public record Questao(int questao, int respostas, int acertos) {

        public Questao {
            if (questao < 1) {
                throw new IllegalArgumentException("A questão do quiz é numerada a partir de 1, e veio " + questao);
            }
            if (respostas < 0 || acertos < 0 || acertos > respostas) {
                throw new IllegalArgumentException("Os acertos da questão " + questao
                        + " vão de zero às respostas, e vieram " + acertos + " de " + respostas);
            }
        }
    }

    public QuizRegistrado {
        Objects.requireNonNull(tipo, "tipo");
        Objects.requireNonNull(registradoEm, "registradoEm");
        if (presentes < 1) {
            throw new IllegalArgumentException("O quiz registrado tem ao menos um presente (RF-28)");
        }
        if (questoes == null || questoes.isEmpty() || questoes.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException("O quiz registrado tem ao menos uma questão aplicada (RF-28)");
        }
        questoes = List.copyOf(questoes);
        if (new HashSet<>(questoes.stream().map(Questao::questao).toList()).size() != questoes.size()) {
            throw new IllegalArgumentException("Uma questão do quiz veio mais de uma vez");
        }
        for (Questao questao : questoes) {
            if (questao.respostas() > presentes) {
                throw new IllegalArgumentException("A questão " + questao.questao() + " tem " + questao.respostas()
                        + " respostas, mais que os " + presentes + " presentes (RN-27)");
            }
        }
    }
}
