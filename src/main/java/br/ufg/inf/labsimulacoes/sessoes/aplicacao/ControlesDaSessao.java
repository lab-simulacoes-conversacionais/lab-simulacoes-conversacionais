package br.ufg.inf.labsimulacoes.sessoes.aplicacao;

import br.ufg.inf.labsimulacoes.eventos.SessaoEncerrada;
import br.ufg.inf.labsimulacoes.sessoes.dominio.EstadoDaSessao;
import br.ufg.inf.labsimulacoes.sessoes.dominio.EstadosDasSessoes;
import br.ufg.inf.labsimulacoes.sessoes.dominio.MotivoDaPausa;
import br.ufg.inf.labsimulacoes.sessoes.dominio.MudancaNaSessao;
import br.ufg.inf.labsimulacoes.sessoes.dominio.ParticipacaoDaTurma;
import br.ufg.inf.labsimulacoes.sessoes.dominio.RegistroDoEncerramento;
import br.ufg.inf.labsimulacoes.sessoes.dominio.Sessao;
import br.ufg.inf.labsimulacoes.sessoes.dominio.SessaoNaoEncontrada;
import br.ufg.inf.labsimulacoes.sessoes.dominio.Sessoes;
import br.ufg.inf.labsimulacoes.sessoes.dominio.TurmaComSessaoEmAndamento;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Pausar, retomar, reiniciar e encerrar a sessão a qualquer momento (RF-17). Só o professor que a
 * iniciou a controla (RN-10, Professor no controle).
 *
 * <p>Cada controle trava a sessão, refaz o estado a partir do PostgreSQL, grava a sessão e o evento e
 * atualiza o estado quente no Redis depois da confirmação. O Redis serve só à leitura da tela; se a
 * chave tiver sumido ou discordar do banco, o estado é refeito dele (RNF-04).
 */
@Service
@PreAuthorize("hasRole('PROFESSOR')")
public class ControlesDaSessao {

    private final Sessoes sessoes;
    private final EstadosDasSessoes estados;
    private final LeituraDaSessao leitura;
    private final LimiteDeTempo limiteDeTempo;
    private final Relogio relogio;
    private final ApplicationEventPublisher eventos;

    ControlesDaSessao(
            Sessoes sessoes,
            EstadosDasSessoes estados,
            LeituraDaSessao leitura,
            LimiteDeTempo limiteDeTempo,
            Relogio relogio,
            ApplicationEventPublisher eventos) {
        this.sessoes = sessoes;
        this.estados = estados;
        this.leitura = leitura;
        this.limiteDeTempo = limiteDeTempo;
        this.relogio = relogio;
        this.eventos = eventos;
    }

    /**
     * O que a tela de projeção mostra; vem do Redis e, se a chave tiver sumido, do banco (RNF-04).
     *
     * <p>O limite de 50 minutos (RN-17) é conferido primeiro com o próprio estado lido, sem ir ao banco.
     * Só quando o tempo passou a sessão é travada e conferida de novo com o banco, numa transação curta.
     * Por isso este método não abre transação: a leitura comum continua só no Redis.
     */
    public EstadoDaSessao estado(long id) {
        Sessao sessao = leitura.doProfessorLogado(sessoes.buscar(id), id);
        EstadoDaSessao estado = estadoAtual(sessao);
        if (sessao.pausarNoLimiteDeTempo(estado, relogio.agora()).isEmpty() || !limiteDeTempo.conferir(id)) {
            return estado;
        }
        return estadoAtual(sessoes.buscar(id).orElseThrow(() -> new SessaoNaoEncontrada(id)));
    }

    /**
     * A sessão do professor logado, com a turma, a versão do cenário e o limite de perguntas, para o
     * cabeçalho e o painel da tela de projeção (RN-10).
     */
    @Transactional(readOnly = true)
    public Sessao sessao(long id) {
        return leitura.doProfessorLogado(sessoes.buscar(id), id);
    }

    /**
     * RF-29: o que ficou gravado no encerramento, para o resumo, sem recalcular. Vazio na sessão aberta e na
     * encerrada antes do RF-29, que não tem contadores (RN-10: só o professor da sessão o vê).
     */
    @Transactional(readOnly = true)
    public Optional<RegistroDoEncerramento> registroDoEncerramento(long id) {
        leitura.doProfessorLogado(sessoes.buscar(id), id);
        return sessoes.registroDoEncerramento(id);
    }

    /**
     * @throws br.ufg.inf.labsimulacoes.sessoes.dominio.SessaoForaDoEstado se já estiver pausada
     * @throws br.ufg.inf.labsimulacoes.sessoes.dominio.SessaoJaEncerrada se já estiver encerrada (RN-19)
     */
    @Transactional
    public EstadoDaSessao pausar(long id) {
        return mudar(id, true, sessao -> sessao.pausar(MotivoDaPausa.MANUAL, relogio.agora()));
    }

    /**
     * @throws br.ufg.inf.labsimulacoes.sessoes.dominio.SessaoForaDoEstado se não estiver pausada
     * @throws br.ufg.inf.labsimulacoes.sessoes.dominio.SessaoJaEncerrada se já estiver encerrada (RN-19)
     * @throws TurmaComSessaoEmAndamento se, durante a pausa, outra sessão tiver começado na turma (RN-10)
     */
    @Transactional
    public EstadoDaSessao retomar(long id) {
        return mudar(id, false, sessao -> {
            if (sessoes.temSessaoEmAndamento(sessao.turmaId())) {
                throw new TurmaComSessaoEmAndamento(sessao.turmaId());
            }
            return sessao.retomar(relogio.agora());
        });
    }

    /**
     * Limpa a tela; perguntas e respostas continuam no registro da sessão (RN-19).
     *
     * @throws br.ufg.inf.labsimulacoes.sessoes.dominio.SessaoJaEncerrada se já estiver encerrada
     */
    @Transactional
    public EstadoDaSessao reiniciar(long id) {
        return mudar(id, false, sessao -> sessao.reiniciar(relogio.agora()));
    }

    /**
     * Encerrada não pode ser reaberta (RN-19). Se a sessão passou dos 50 minutos sem ninguém conferir, a
     * pausa do limite entra antes, e o tempo de conversa fica em 50 minutos (RN-17).
     *
     * <p>RF-29, RN-28: na mesma transação, grava a participação da turma, se o professor a registrou, e os
     * contadores: as perguntas da turma e as respostas da IA, contadas no banco com a sessão travada, a duração
     * efetiva e o tempo em pausa, com a pausa aberta fechada no encerramento. Tudo sai num único comando, e o
     * Redis só é gravado depois da confirmação. Uma resposta que termine de chegar depois disso soma no contador
     * ao ser gravada ({@link ConversaDaSessao}).
     *
     * <p>Publica {@link SessaoEncerrada} na mesma transação, com os valores gravados, e não recalculados; sem
     * nota, o engajamento vai nulo. O registro de publicação do Spring Modulith o guarda junto com o
     * encerramento, então ele só sai se o encerramento for confirmado.
     *
     * @param participacao a nota da participação, ou a escolha explícita de não registrá-la
     * @throws br.ufg.inf.labsimulacoes.sessoes.dominio.SessaoJaEncerrada se já estiver encerrada; nada é
     *     regravado nem publicado
     */
    @Transactional
    public EstadoDaSessao encerrar(long id, ParticipacaoDaTurma participacao) {
        Objects.requireNonNull(participacao, "participacao");
        Sessao sessao = leitura.doProfessorLogado(sessoes.buscarParaAlterar(id), id);
        EstadoDaSessao antes = leitura.doBanco(id);
        Optional<MudancaNaSessao> peloTempo = limiteDeTempo.pausarSeChegou(sessao, antes);
        if (peloTempo.isPresent()) {
            sessao = peloTempo.get().sessao();
            antes = antes.aplicar(peloTempo.get().evento());
        }
        Sessao encerrada = sessao.encerrar(relogio.agora());
        EstadoDaSessao depois = antes.encerrar(encerrada.encerradaEm());
        RegistroDoEncerramento registro = RegistroDoEncerramento.calcular(
                encerrada, depois, participacao.nota().orElse(null), sessoes.contarRespostasDaIa(id));
        sessoes.registrarEncerramento(encerrada, registro);
        eventos.publishEvent(encerramento(encerrada, registro));
        estados.gravar(depois);
        return depois;
    }

    /** O evento com os mesmos valores gravados na sessão: só ids, números e datas (RNF-01). */
    private static SessaoEncerrada encerramento(Sessao encerrada, RegistroDoEncerramento registro) {
        return new SessaoEncerrada(
                encerrada.id(),
                encerrada.versaoId(),
                encerrada.turmaId(),
                encerrada.professorId(),
                registro.comNota() ? registro.nota().valor() : null,
                registro.perguntasDaTurma(),
                registro.respostasDaIa(),
                registro.duracaoEfetivaSeg(),
                registro.tempoEmPausaSeg(),
                encerrada.iniciadaEm(),
                encerrada.encerradaEm());
    }

    /**
     * Trava a sessão, aplica a pausa dos 50 minutos se ela chegou (RN-17) e só então o controle, para o
     * histórico ficar na ordem certa.
     *
     * @param pausaPeloTempoBasta se a pausa pelo tempo já cumpre o controle pedido, como quando o professor
     *     clica em pausar no mesmo momento: então ele não é aplicado de novo
     */
    private EstadoDaSessao mudar(long id, boolean pausaPeloTempoBasta, Function<Sessao, MudancaNaSessao> controle) {
        Sessao sessao = leitura.doProfessorLogado(sessoes.buscarParaAlterar(id), id);
        EstadoDaSessao antes = leitura.doBanco(id);
        Optional<MudancaNaSessao> peloTempo = limiteDeTempo.pausarSeChegou(sessao, antes);
        if (peloTempo.isPresent()) {
            sessao = peloTempo.get().sessao();
            antes = antes.aplicar(peloTempo.get().evento());
            if (pausaPeloTempoBasta) {
                estados.gravar(antes);
                return antes;
            }
        }
        MudancaNaSessao mudanca = controle.apply(sessao);
        sessoes.salvar(mudanca.sessao());
        sessoes.registrar(id, mudanca.evento());
        EstadoDaSessao depois = antes.aplicar(mudanca.evento());
        estados.gravar(depois);
        return depois;
    }

    /**
     * Só para a leitura da tela: o estado do Redis, se ele concordar com o banco. Uma chave que
     * discorda, porque uma gravação no Redis falhou depois da confirmação, é descartada e o estado é
     * refeito do banco. Uma chave desatualizada que passe pela conferência é corrigida na próxima
     * gravação, porque os controles nunca partem do Redis.
     */
    private EstadoDaSessao estadoAtual(Sessao sessao) {
        return estados.buscar(sessao.id())
                .filter(estado -> concorda(estado, sessao))
                .orElseGet(() -> {
                    EstadoDaSessao estado = leitura.doBanco(sessao.id());
                    estados.gravar(estado);
                    return estado;
                });
    }

    private static boolean concorda(EstadoDaSessao estado, Sessao sessao) {
        return estado.status() == sessao.status() && estado.motivoDaPausa() == sessao.motivoDaPausa();
    }
}
