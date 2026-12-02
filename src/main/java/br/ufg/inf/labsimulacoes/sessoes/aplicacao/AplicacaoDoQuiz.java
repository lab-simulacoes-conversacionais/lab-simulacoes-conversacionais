package br.ufg.inf.labsimulacoes.sessoes.aplicacao;

import br.ufg.inf.labsimulacoes.cenarios.CenariosAprovados;
import br.ufg.inf.labsimulacoes.cenarios.QuestaoAprovada;
import br.ufg.inf.labsimulacoes.sessoes.dominio.QuizIndisponivel;
import br.ufg.inf.labsimulacoes.sessoes.dominio.ResultadoDoQuiz;
import br.ufg.inf.labsimulacoes.sessoes.dominio.ResultadosDoQuiz;
import br.ufg.inf.labsimulacoes.sessoes.dominio.Sessao;
import br.ufg.inf.labsimulacoes.sessoes.dominio.Sessoes;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Aplicação do quiz em sala (RF-28). O professor projeta as questões depois da simulação, a turma
 * responde sem se identificar e ele registra só a contagem por alternativa e o número de presentes
 * (RN-27). Só o professor que conduz a sessão aplica o quiz dela (RN-10).
 *
 * <p>O quiz é o da versão do cenário com que a sessão começou (RN-08), mesmo que o cenário tenha outra
 * vigente. O registro vale em qualquer estado da sessão, inclusive encerrada, porque a contagem de papéis ou
 * cartões pode terminar depois da aula, e pode ser refeito para corrigir uma contagem.
 */
@Service
@PreAuthorize("hasRole('PROFESSOR')")
public class AplicacaoDoQuiz {

    private static final Logger LOG = LoggerFactory.getLogger(AplicacaoDoQuiz.class);

    private final Sessoes sessoes;
    private final ResultadosDoQuiz resultados;
    private final CenariosAprovados cenarios;
    private final LeituraDaSessao leitura;
    private final Relogio relogio;
    private final ApplicationEventPublisher eventos;

    AplicacaoDoQuiz(
            Sessoes sessoes,
            ResultadosDoQuiz resultados,
            CenariosAprovados cenarios,
            LeituraDaSessao leitura,
            Relogio relogio,
            ApplicationEventPublisher eventos) {
        this.sessoes = sessoes;
        this.resultados = resultados;
        this.cenarios = cenarios;
        this.leitura = leitura;
        this.relogio = relogio;
        this.eventos = eventos;
    }

    /**
     * As questões para projetar e o resultado já registrado, se houver.
     *
     * @throws br.ufg.inf.labsimulacoes.sessoes.dominio.SessaoNaoEncontrada se a sessão não existir
     * @throws org.springframework.security.access.AccessDeniedException se ela for de outro professor
     * @throws QuizIndisponivel se a versão do cenário da sessão não tiver quiz
     */
    @Transactional(readOnly = true)
    public QuizDaSessao quiz(long sessaoId) {
        Sessao sessao = leitura.doProfessorLogado(sessoes.buscar(sessaoId), sessaoId);
        return new QuizDaSessao(sessaoId, questoes(sessao), resultados.buscar(sessaoId));
    }

    /**
     * Grava os presentes e a contagem por alternativa, no lugar do registro anterior, se houver. Publica o
     * {@link br.ufg.inf.labsimulacoes.eventos.QuizRegistrado} na mesma transação, com o resultado gravado (RF-31).
     *
     * @throws br.ufg.inf.labsimulacoes.sessoes.dominio.SessaoNaoEncontrada se a sessão não existir
     * @throws org.springframework.security.access.AccessDeniedException se ela for de outro professor
     * @throws QuizIndisponivel se a versão do cenário da sessão não tiver quiz
     * @throws IllegalArgumentException se alguma questão não existir no quiz da sessão
     */
    @Transactional
    public QuizDaSessao registrar(long sessaoId, ResultadoDoQuiz resultado) {
        // Trava a sessão: dois registros ao mesmo tempo não misturam as contagens.
        Sessao sessao = leitura.doProfessorLogado(sessoes.buscarParaAlterar(sessaoId), sessaoId);
        List<QuestaoAprovada> questoes = questoes(sessao);
        resultado.conferirCom(questoes.size());
        Instant em = depoisDoRegistroAnterior(sessaoId);
        resultados.registrar(sessaoId, sessao.versaoId(), resultado, em);
        // RF-31: o resultado vai às métricas na mesma transação, como ficou gravado, e substitui o anterior inteiro.
        ResultadoDoQuiz gravado = resultados.buscar(sessaoId)
                .orElseThrow(() -> new IllegalStateException("O quiz da sessão " + sessaoId + " não foi gravado"));
        eventos.publishEvent(EventosDaSessao.quizRegistrado(sessao, questoes, gravado, em));
        // Só ids e quantidades, sem nenhum texto (RNF-01).
        LOG.info("Quiz registrado na sessão {}: {} presentes, {} de {} questões",
                sessaoId, resultado.presentes(), resultado.questoes().size(), questoes.size());
        return new QuizDaSessao(sessaoId, questoes, Optional.of(resultado));
    }

    /**
     * O momento do registro, em microssegundos como o banco guarda, e sempre depois do registro anterior da mesma
     * sessão, lido com a sessão travada: a correção vale mais que o registro que ela corrige, nas métricas.
     */
    private Instant depoisDoRegistroAnterior(long sessaoId) {
        Instant agora = relogio.agora().truncatedTo(ChronoUnit.MICROS);
        return resultados.registradoEm(sessaoId)
                .map(anterior -> anterior.plus(1, ChronoUnit.MICROS))
                .filter(minimo -> minimo.isAfter(agora))
                .orElse(agora);
    }

    private List<QuestaoAprovada> questoes(Sessao sessao) {
        List<QuestaoAprovada> questoes = cenarios.versaoAprovada(sessao.versaoId())
                .orElseThrow(() -> new IllegalStateException(
                        "A versão " + sessao.versaoId() + " da sessão " + sessao.id() + " não está aprovada"))
                .quiz();
        if (questoes.isEmpty()) {
            throw new QuizIndisponivel(sessao.id());
        }
        return questoes;
    }
}
