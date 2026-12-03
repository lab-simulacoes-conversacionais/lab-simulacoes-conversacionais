package br.ufg.inf.labsimulacoes.sessoes.apresentacao;

import br.ufg.inf.labsimulacoes.cenarios.QuestaoAprovada;
import br.ufg.inf.labsimulacoes.cenarios.VersaoAprovada;
import br.ufg.inf.labsimulacoes.sessoes.aplicacao.QuizDaSessao;
import br.ufg.inf.labsimulacoes.sessoes.dominio.RespostasDaQuestao;
import br.ufg.inf.labsimulacoes.sessoes.dominio.Sessao;
import br.ufg.inf.labsimulacoes.sessoes.dominio.StatusDaSessao;
import java.util.Collections;
import java.util.List;

/**
 * O que a tela do quiz mostra (RF-28): a questão projetada à esquerda e, no painel do professor, os presentes e
 * a contagem por alternativa. Volta com o que foi digitado quando o servidor recusa o registro.
 *
 * @param contagens a contagem das quatro alternativas de cada questão, na ordem do quiz; zeros se ainda não
 *     houver registro
 * @param presentes o número informado; nulo antes do primeiro registro
 * @param questaoAtual a questão que a tela abre, a partir de 1: a do erro, quando há um
 * @param controle a sessão de controle (RF-30) não mostra o aviso de IA, porque não teve personagem
 */
record TelaDoQuiz(
        long sessaoId,
        String titulo,
        String cabecalho,
        String turma,
        boolean controle,
        boolean encerrada,
        List<QuestaoAprovada> questoes,
        List<List<Integer>> contagens,
        Integer presentes,
        boolean registrado,
        int questaoAtual,
        String erro) {

    static final List<String> LETRAS = List.of("A", "B", "C", "D");

    /** A tela com o registro gravado, se houver, ou zerada. */
    static TelaDoQuiz de(Sessao sessao, VersaoAprovada versao, String turma, QuizDaSessao quiz) {
        List<List<Integer>> contagens = quiz.questoes().stream()
                .map(questao -> quiz.resultado()
                        .flatMap(resultado -> resultado.daQuestao(questao.numero()))
                        .map(RespostasDaQuestao::porAlternativa)
                        .orElse(zeros()))
                .toList();
        Integer presentes = quiz.resultado().map(resultado -> resultado.presentes()).orElse(null);
        return new TelaDoQuiz(sessao.id(), versao.titulo(), TelaDaSessao.cabecalho(versao), turma, sessao.controle(),
                sessao.status() == StatusDaSessao.ENCERRADA, quiz.questoes(), contagens, presentes,
                quiz.resultado().isPresent(), 1, null);
    }

    /** A mesma tela com o que o professor digitou e o motivo da recusa, aberta na questão a corrigir. */
    TelaDoQuiz recusada(List<List<Integer>> digitadas, Integer presentesDigitados, int questao, String motivo) {
        return new TelaDoQuiz(sessaoId, titulo, cabecalho, turma, controle, encerrada, questoes, digitadas,
                presentesDigitados, registrado, Math.max(1, questao), motivo);
    }

    static List<Integer> zeros() {
        return Collections.nCopies(RespostasDaQuestao.NUMERO_DE_ALTERNATIVAS, 0);
    }

    public String letra(int posicao) {
        return LETRAS.get(posicao);
    }

    /** Em {@code long}, como {@link RespostasDaQuestao#total()}, para contagens enormes não estourarem. */
    public long total(int indice) {
        return contagens.get(indice).stream().mapToLong(Integer::longValue).sum();
    }
}
