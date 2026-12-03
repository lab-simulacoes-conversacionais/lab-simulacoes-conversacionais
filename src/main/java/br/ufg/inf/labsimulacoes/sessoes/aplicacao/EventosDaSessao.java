package br.ufg.inf.labsimulacoes.sessoes.aplicacao;

import br.ufg.inf.labsimulacoes.cenarios.QuestaoAprovada;
import br.ufg.inf.labsimulacoes.eventos.QuizRegistrado;
import br.ufg.inf.labsimulacoes.eventos.RegistroDaSessaoAtualizado;
import br.ufg.inf.labsimulacoes.eventos.SessaoEncerrada;
import br.ufg.inf.labsimulacoes.sessoes.dominio.RegistroDoEncerramento;
import br.ufg.inf.labsimulacoes.sessoes.dominio.ResultadoDoQuiz;
import br.ufg.inf.labsimulacoes.sessoes.dominio.Sessao;
import br.ufg.inf.labsimulacoes.sessoes.dominio.Sessoes;
import br.ufg.inf.labsimulacoes.sessoes.dominio.StatusDaSessao;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Os eventos de domínio que as sessões publicam para os outros módulos. */
final class EventosDaSessao {

    private EventosDaSessao() {}

    /**
     * RF-29: o evento com os mesmos valores gravados na sessão: só ids, números, datas e o tipo (RNF-01). O tipo
     * do evento tem os mesmos nomes do tipo da sessão (RF-30).
     */
    static SessaoEncerrada encerramento(Sessao encerrada, RegistroDoEncerramento registro) {
        return new SessaoEncerrada(
                encerrada.id(),
                encerrada.versaoId(),
                encerrada.turmaId(),
                encerrada.professorId(),
                SessaoEncerrada.Tipo.valueOf(encerrada.tipo().name()),
                registro.comNota() ? registro.nota().valor() : null,
                registro.perguntasDaTurma(),
                registro.respostasDaIa(),
                registro.duracaoEfetivaSeg(),
                registro.tempoEmPausaSeg(),
                encerrada.iniciadaEm(),
                encerrada.encerradaEm());
    }

    /**
     * RF-28, RF-31: o resultado do quiz como ficou gravado, com o acerto de cada questão aplicada: a contagem da
     * alternativa correta, que só Sessões conhece, pela versão aprovada. O evento leva o número, e não a alternativa.
     *
     * @param questoes o quiz da versão da sessão, numerado a partir de 1
     * @param gravado o resultado lido depois de gravado
     * @param registradoEm o momento gravado com o resultado
     */
    static QuizRegistrado quizRegistrado(
            Sessao sessao, List<QuestaoAprovada> questoes, ResultadoDoQuiz gravado, Instant registradoEm) {
        Map<Integer, QuestaoAprovada> porNumero =
                questoes.stream().collect(Collectors.toMap(QuestaoAprovada::numero, Function.identity()));
        List<QuizRegistrado.Questao> aplicadas = gravado.questoes().stream()
                .map(respostas -> {
                    QuestaoAprovada questao = porNumero.get(respostas.questao());
                    if (questao == null) {
                        throw new IllegalStateException("A questão " + respostas.questao()
                                + " não existe no quiz da versão " + sessao.versaoId());
                    }
                    return new QuizRegistrado.Questao(
                            respostas.questao(),
                            Math.toIntExact(respostas.total()),
                            respostas.porAlternativa().get(questao.correta()));
                })
                .toList();
        return new QuizRegistrado(
                sessao.id(),
                sessao.versaoId(),
                sessao.turmaId(),
                SessaoEncerrada.Tipo.valueOf(sessao.tipo().name()),
                gravado.presentes(),
                aplicadas,
                registradoEm);
    }

    /**
     * RF-29: o retrato da sessão encerrada cujos contadores acabaram de mudar, lido da linha gravada na mesma
     * transação, e não recalculado. Sem o professor (RN-31).
     *
     * <p>O momento é o da mudança, em microssegundos como o banco guarda, e sempre depois do encerramento: se o
     * relógio não tiver andado, fica um microssegundo depois, para o retrato novo valer mais que o do
     * {@link SessaoEncerrada}.
     *
     * <p>Premissa: cada sessão publica no máximo um {@link RegistroDaSessaoAtualizado}, então o retrato anterior é
     * sempre o do encerramento, e basta ficar depois dele. As duas fontes não se cruzam:
     *
     * <ul>
     *   <li>a resposta que chega depois do encerramento só soma, e só publica, na sessão com contadores, e a sessão
     *       encerrada não aceita resposta nova, com uma resposta por vez (no máximo uma chega depois);
     *   <li>a retenção só publica quando os contadores faltavam, na sessão anterior ao RF-29, e só uma vez, porque
     *       depois dela os contadores existem.
     * </ul>
     *
     * <p>Os testes estão no {@code RecalculoNasMetricasTest}. Se surgir um segundo publicador para a mesma sessão, o
     * momento precisa passar a ficar depois da última atualização publicada, como o quiz faz
     * ({@code AplicacaoDoQuiz.depoisDoRegistroAnterior}); isso pede guardar esse momento na sessão, numa coluna nova
     * ({@code sessao.registro_atualizado_em}), porque o Sessões não o guarda hoje.
     *
     * @throws IllegalStateException se a sessão não existir, não estiver encerrada ou estiver sem os contadores
     */
    static RegistroDaSessaoAtualizado atualizacao(Sessoes sessoes, long sessaoId, Instant agora) {
        Sessao sessao = sessoes.buscar(sessaoId)
                .filter(lida -> lida.status() == StatusDaSessao.ENCERRADA)
                .orElseThrow(() -> new IllegalStateException("A sessão " + sessaoId + " não está encerrada"));
        RegistroDoEncerramento registro = sessoes.registroDoEncerramento(sessaoId)
                .orElseThrow(() -> new IllegalStateException("A sessão " + sessaoId + " está sem os contadores"));
        Instant mudanca = agora.truncatedTo(ChronoUnit.MICROS);
        if (!mudanca.isAfter(sessao.encerradaEm())) {
            mudanca = sessao.encerradaEm().plus(1, ChronoUnit.MICROS);
        }
        return new RegistroDaSessaoAtualizado(
                sessao.id(),
                sessao.versaoId(),
                sessao.turmaId(),
                SessaoEncerrada.Tipo.valueOf(sessao.tipo().name()),
                registro.comNota() ? registro.nota().valor() : null,
                registro.perguntasDaTurma(),
                registro.respostasDaIa(),
                registro.duracaoEfetivaSeg(),
                registro.tempoEmPausaSeg(),
                sessao.iniciadaEm(),
                sessao.encerradaEm(),
                mudanca);
    }
}
