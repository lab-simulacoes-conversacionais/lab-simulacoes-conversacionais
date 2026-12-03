package br.ufg.inf.labsimulacoes.sessoes.dominio;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/**
 * Sessão coletiva em sala (RF-14, RF-17). Fica ligada ao professor, à turma e à versão do cenário,
 * nunca ao cenário genérico (RN-10, Stack, seção 6). Cada controle é um método que confere o estado
 * antes de mudar, para que cada regra tenha um teste próprio, sem banco nem tela.
 *
 * @param id {@code null} enquanto não foi gravada
 * @param versaoId versão aprovada vigente no início da sessão (RN-01)
 * @param tipo simulação ou controle, escolhido no início (RF-30)
 * @param limiteDePerguntas quantas perguntas da turma a sessão aceita, lido dos parâmetros no início e
 *     guardado, para uma alteração do administrador não mudar uma aula em andamento (RN-18)
 * @param motivoDaPausa presente só quando a sessão está pausada
 * @param encerradaEm presente só quando a sessão está encerrada
 */
public record Sessao(
        Long id,
        long professorId,
        long turmaId,
        long versaoId,
        TipoDaSessao tipo,
        int limiteDePerguntas,
        StatusDaSessao status,
        MotivoDaPausa motivoDaPausa,
        Instant iniciadaEm,
        Instant encerradaEm) {

    /** RN-17: uma hora-aula. Aos 50 minutos de conversa, a sessão pausa sozinha. */
    public static final Duration LIMITE_DE_TEMPO = Duration.ofMinutes(50);

    public Sessao {
        Objects.requireNonNull(tipo, "tipo");
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(iniciadaEm, "iniciadaEm");
        if (limiteDePerguntas < 1) {
            throw new IllegalArgumentException("A sessão precisa aceitar ao menos uma pergunta: " + limiteDePerguntas);
        }
        if ((status == StatusDaSessao.PAUSADA) != (motivoDaPausa != null)) {
            throw new IllegalArgumentException("Só a sessão pausada tem motivo de pausa, e ela sempre tem");
        }
        if ((status == StatusDaSessao.ENCERRADA) != (encerradaEm != null)) {
            throw new IllegalArgumentException("Só a sessão encerrada tem data de encerramento, e ela sempre tem");
        }
    }

    /** Uma sessão de simulação, o único tipo que existia antes da sessão de controle (RF-30). */
    public Sessao(
            Long id,
            long professorId,
            long turmaId,
            long versaoId,
            int limiteDePerguntas,
            StatusDaSessao status,
            MotivoDaPausa motivoDaPausa,
            Instant iniciadaEm,
            Instant encerradaEm) {
        this(id, professorId, turmaId, versaoId, TipoDaSessao.SIMULACAO, limiteDePerguntas, status, motivoDaPausa,
                iniciadaEm, encerradaEm);
    }

    /** A sessão de simulação começa em andamento (RF-14). */
    public static Sessao iniciar(long professorId, long turmaId, long versaoId, int limiteDePerguntas, Instant em) {
        return new Sessao(null, professorId, turmaId, versaoId, TipoDaSessao.SIMULACAO, limiteDePerguntas,
                StatusDaSessao.EM_ANDAMENTO, null, em, null);
    }

    /**
     * RF-30: a sessão de controle, uma aula expositiva sem simulação, também começa em andamento e segue os
     * mesmos controles e o mesmo encerramento (RF-29), mas sem conversa. Ela fica ligada à versão vigente do
     * cenário, para aplicar o mesmo quiz da simulação (RN-30).
     *
     * @param questoesDoQuiz quantas questões o quiz da versão tem
     * @throws VersaoSemQuiz se a versão não tiver quiz, porque a sessão de controle não teria o que comparar
     */
    public static Sessao iniciarControle(
            long professorId, long turmaId, long versaoId, int questoesDoQuiz, int limiteDePerguntas, Instant em) {
        if (questoesDoQuiz < 1) {
            throw new VersaoSemQuiz(versaoId);
        }
        return new Sessao(null, professorId, turmaId, versaoId, TipoDaSessao.CONTROLE, limiteDePerguntas,
                StatusDaSessao.EM_ANDAMENTO, null, em, null);
    }

    public Sessao comId(long novoId) {
        return new Sessao(novoId, professorId, turmaId, versaoId, tipo, limiteDePerguntas, status, motivoDaPausa,
                iniciadaEm, encerradaEm);
    }

    /** RF-30: a sessão de controle é uma aula expositiva, sem conversa com o personagem. */
    public boolean controle() {
        return tipo == TipoDaSessao.CONTROLE;
    }

    /** RN-10: a sessão é do professor que a iniciou, e só ele a controla. */
    public boolean conduzidaPor(long usuarioId) {
        return professorId == usuarioId;
    }

    /**
     * Confere se a turma pode fazer mais uma pergunta: só com a sessão em andamento, depois de a anterior
     * ser respondida e até o limite guardado no início (RN-18). Reiniciar não zera a contagem (RN-19).
     *
     * @param estado o estado atual da sessão, com as perguntas feitas e a tela
     * @throws SessaoSemConversa se a sessão for de controle (RF-30)
     * @throws SessaoJaEncerrada se a sessão já terminou (RN-19)
     * @throws SessaoForaDoEstado se ela estiver pausada
     * @throws PerguntaSemResposta se a pergunta anterior ainda espera a resposta
     * @throws LimiteDePerguntasAtingido se a turma já fez todas as perguntas (RN-18)
     */
    public void aceitarPergunta(EstadoDaSessao estado) {
        exigirConversa();
        exigir(StatusDaSessao.EM_ANDAMENTO, "enviar pergunta para");
        if (estado.perguntaPendente().isPresent()) {
            throw new PerguntaSemResposta(id);
        }
        if (perguntasRestantes(estado.perguntasDaTurma()) == 0) {
            throw new LimiteDePerguntasAtingido(id, limiteDePerguntas);
        }
    }

    /** RN-18: quantas perguntas a turma ainda pode fazer; zero quando é hora de sugerir o quiz. */
    public int perguntasRestantes(int perguntasFeitas) {
        return Math.max(0, limiteDePerguntas - perguntasFeitas);
    }

    /**
     * O personagem só responde com a sessão em andamento: depois de uma pausa, quem decide continuar é o
     * professor (RN-17, RN-20).
     *
     * @throws SessaoSemConversa se a sessão for de controle (RF-30)
     * @throws SessaoJaEncerrada se a sessão já terminou (RN-19)
     * @throws SessaoForaDoEstado se ela estiver pausada
     */
    public void aceitarResposta() {
        exigirConversa();
        exigir(StatusDaSessao.EM_ANDAMENTO, "responder na");
    }

    /**
     * @throws SessaoJaEncerrada se a sessão já terminou (RN-19)
     * @throws SessaoForaDoEstado se ela já estiver pausada
     */
    public MudancaNaSessao pausar(MotivoDaPausa motivo, Instant em) {
        Objects.requireNonNull(motivo, "motivo");
        exigir(StatusDaSessao.EM_ANDAMENTO, "pausar");
        return new MudancaNaSessao(comStatus(StatusDaSessao.PAUSADA, motivo, null), EventoDaSessao.pausa(motivo, em));
    }

    /**
     * O filtro de conteúdo bloqueou uma pergunta ou uma frase da resposta (RN-20). A sessão em andamento
     * pausa com o motivo {@link MotivoDaPausa#CONTEUDO_BLOQUEADO}, e quem retoma é o professor. A que já
     * foi pausada ou encerrada enquanto a pergunta era moderada ou a resposta chegava fica como está: o
     * caso vai ao curador do mesmo jeito.
     *
     * @return a pausa, ou vazio se a sessão não estava em andamento
     */
    public Optional<MudancaNaSessao> bloquearConteudo(Instant em) {
        return status == StatusDaSessao.EM_ANDAMENTO
                ? Optional.of(pausar(MotivoDaPausa.CONTEUDO_BLOQUEADO, em))
                : Optional.empty();
    }

    /**
     * O cenário foi suspenso pelas regras de gravidade durante a aula (RN-25). A sessão em andamento pausa com
     * o motivo {@link MotivoDaPausa#CENARIO_SUSPENSO}; o professor encerra ou retoma depois de corrigir o erro
     * com a turma. A pausada e a encerrada ficam como estão. A sessão de controle também: ela não mostra nada
     * gerado pela IA, então não há erro a corrigir com a turma (RF-30).
     *
     * @return a pausa, ou vazio se a sessão não estava em andamento ou é de controle
     */
    public Optional<MudancaNaSessao> suspenderCenario(Instant em) {
        return status == StatusDaSessao.EM_ANDAMENTO && !controle()
                ? Optional.of(pausar(MotivoDaPausa.CENARIO_SUSPENSO, em))
                : Optional.empty();
    }

    /**
     * RN-17: aos 50 minutos de conversa, sem contar as pausas, a sessão pausa sozinha, e só continua se o
     * professor confirmar, retomando. Isso acontece uma vez só: depois da confirmação, ela não pausa de
     * novo pelo tempo.
     *
     * <p>A pausa é registrada no momento exato em que a conversa completou 50 minutos, mesmo que a
     * conferência venha um pouco depois. Assim o tempo de conversa da sessão fica em 50 minutos, e não
     * cresce com o atraso de quem conferiu. A exceção é quando algo já foi registrado depois desse
     * momento, como uma pausa e retomada do professor ou uma mensagem: a pausa fica no último registro,
     * nunca antes dele, porque o histórico é refeito em ordem de data e sairia fora de ordem.
     *
     * @param estado o estado atual da sessão, com as pausas já feitas
     * @param agora o momento da conferência
     * <p>A sessão de controle não pausa pelo tempo: o limite existe para interromper a conversa com o
     * personagem, que ela não tem (RF-30).
     *
     * @return a pausa, ou vazio se a sessão não está em andamento, é de controle, não chegou aos 50 minutos
     *     ou já pausou por isso antes
     */
    public Optional<MudancaNaSessao> pausarNoLimiteDeTempo(EstadoDaSessao estado, Instant agora) {
        if (status != StatusDaSessao.EM_ANDAMENTO || controle() || estado.limiteDeTempoAtingido()) {
            return Optional.empty();
        }
        Duration excedente = estado.tempoDeConversaAte(agora).minus(LIMITE_DE_TEMPO);
        if (excedente.isNegative()) {
            return Optional.empty();
        }
        Instant aosCinquentaMinutos = agora.minus(excedente);
        Instant em = estado.ultimaAtividade()
                .filter(ultima -> ultima.isAfter(aosCinquentaMinutos))
                .orElse(aosCinquentaMinutos);
        return Optional.of(pausar(MotivoDaPausa.LIMITE_50_MINUTOS, em));
    }

    /**
     * Vale para qualquer motivo de pausa: depois de um bloqueio, do limite de 50 minutos ou de uma
     * suspensão, quem decide continuar é o professor (RN-17, RN-20, RN-25).
     *
     * @throws SessaoJaEncerrada se a sessão já terminou (RN-19)
     * @throws SessaoForaDoEstado se ela não estiver pausada
     */
    public MudancaNaSessao retomar(Instant em) {
        exigir(StatusDaSessao.PAUSADA, "retomar");
        return new MudancaNaSessao(comStatus(StatusDaSessao.EM_ANDAMENTO, null, null), EventoDaSessao.retomada(em));
    }

    /**
     * Não muda o estado: marca o ponto de corte a partir do qual a tela e o histórico enviado à IA
     * recomeçam. O que já aconteceu continua no registro da sessão (RN-19).
     *
     * @throws SessaoJaEncerrada se a sessão já terminou
     */
    public MudancaNaSessao reiniciar(Instant em) {
        exigirAberta("reiniciar");
        return new MudancaNaSessao(this, EventoDaSessao.reinicio(em));
    }

    /**
     * Encerra a sessão, pausada ou não. Encerrada não pode ser reaberta: para continuar o tema,
     * inicia-se outra sessão (RN-19).
     *
     * @throws SessaoJaEncerrada se ela já tiver sido encerrada
     */
    public Sessao encerrar(Instant em) {
        Objects.requireNonNull(em, "em");
        exigirAberta("encerrar");
        return comStatus(StatusDaSessao.ENCERRADA, null, em);
    }

    /**
     * RN-28: só a sessão encerrada com a participação da turma registrada entra nas métricas. A que o professor
     * encerrou sem a nota fica de fora, e também a encerrada antes do registro existir, que não tem registro.
     *
     * <p>As métricas não usam este método: o módulo Métricas aplica a regra em {@code CriterioDasMetricas}, sobre o
     * que recebe pelos eventos. Ele continua aqui, sem uso em produção, como a mesma regra vista de Sessões.
     *
     * @param registro o registro do encerramento desta sessão, ou {@code null} se ela não tiver
     */
    public boolean entraNasMetricas(RegistroDoEncerramento registro) {
        return status == StatusDaSessao.ENCERRADA && registro != null && registro.comNota();
    }

    /**
     * RN-33: o último momento registrado na sessão: o início, a última pausa, retomada ou reinício, a última
     * mensagem ou o encerramento, o que for mais recente.
     *
     * @param estado o estado desta sessão, refeito do banco com as mensagens
     * @throws IllegalArgumentException se o estado for de outra sessão
     */
    public Instant ultimoRegistro(EstadoDaSessao estado) {
        Objects.requireNonNull(estado, "estado");
        if (id == null || id != estado.sessaoId()) {
            throw new IllegalArgumentException(
                    "A sessão " + id + " e o estado da sessão " + estado.sessaoId() + " não combinam");
        }
        Instant ultimo = estado.ultimaAtividade().filter(iniciadaEm::isBefore).orElse(iniciadaEm);
        return encerradaEm != null && encerradaEm.isAfter(ultimo) ? encerradaEm : ultimo;
    }

    /**
     * RN-33: depois do prazo, a conversa só é apagada da sessão encerrada que já tem os contadores do RF-29, de onde
     * saem as métricas depois da exclusão, e que está há mais de {@code semAtividade} sem nenhum registro. A espera
     * garante que uma resposta da IA ainda chegando não seja gravada depois da exclusão, sem a pergunta.
     *
     * @param registro os contadores gravados na sessão, ou {@code null} se ela ainda não os tem
     * @param estado o estado desta sessão, refeito do banco com as mensagens
     * @param agora o momento da retenção
     * @param semAtividade por quanto tempo, no mínimo, a sessão precisa estar sem registro
     */
    public boolean conversaPodeSerApagada(
            RegistroDoEncerramento registro, EstadoDaSessao estado, Instant agora, Duration semAtividade) {
        return status == StatusDaSessao.ENCERRADA && registro != null && parada(estado, agora, semAtividade);
    }

    /**
     * RN-33: a sessão aberta, em andamento ou pausada, que está há mais de {@code semAtividade} sem nenhum registro
     * ficou esquecida: o professor não a encerrou. Depois do prazo, a retenção a encerra, para as conversas dela não
     * ficarem guardadas para sempre.
     *
     * @param estado o estado desta sessão, refeito do banco com as mensagens
     * @param agora o momento da retenção
     * @param semAtividade por quanto tempo, no mínimo, a sessão precisa estar sem registro
     */
    public boolean esquecida(EstadoDaSessao estado, Instant agora, Duration semAtividade) {
        return status != StatusDaSessao.ENCERRADA && parada(estado, agora, semAtividade);
    }

    /**
     * RN-33: a retenção encerra a sessão esquecida no último registro dela, e não na hora da retenção, para o tempo
     * em pausa não contar os dias em que ela ficou esquecida.
     *
     * @param estado o estado desta sessão, refeito do banco com as mensagens
     * @throws SessaoJaEncerrada se ela já tiver sido encerrada
     */
    public Sessao encerrarEsquecida(EstadoDaSessao estado) {
        return encerrar(ultimoRegistro(estado));
    }

    /** Se a sessão está há mais de {@code semAtividade} sem nenhum registro. */
    private boolean parada(EstadoDaSessao estado, Instant agora, Duration semAtividade) {
        Objects.requireNonNull(agora, "agora");
        Objects.requireNonNull(semAtividade, "semAtividade");
        return ultimoRegistro(estado).isBefore(agora.minus(semAtividade));
    }

    private void exigirConversa() {
        if (controle()) {
            throw new SessaoSemConversa(id);
        }
    }

    private void exigir(StatusDaSessao esperado, String acao) {
        exigirAberta(acao);
        if (status != esperado) {
            throw new SessaoForaDoEstado(id, acao, status);
        }
    }

    private void exigirAberta(String acao) {
        if (status == StatusDaSessao.ENCERRADA) {
            throw new SessaoJaEncerrada(id, acao);
        }
    }

    private Sessao comStatus(StatusDaSessao novo, MotivoDaPausa motivo, Instant encerramento) {
        return new Sessao(
                id, professorId, turmaId, versaoId, tipo, limiteDePerguntas, novo, motivo, iniciadaEm, encerramento);
    }
}
