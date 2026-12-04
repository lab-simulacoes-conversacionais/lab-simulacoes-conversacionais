package br.ufg.inf.labsimulacoes.sessoes.aplicacao;

import br.ufg.inf.labsimulacoes.cenarios.CenariosAprovados;
import br.ufg.inf.labsimulacoes.cenarios.CotaDePerguntas;
import br.ufg.inf.labsimulacoes.cenarios.VersaoAprovada;
import br.ufg.inf.labsimulacoes.eventos.ConteudoBloqueado;
import br.ufg.inf.labsimulacoes.ia.AdaptadorDeIa;
import br.ufg.inf.labsimulacoes.ia.BloqueioDeDadosPessoais;
import br.ufg.inf.labsimulacoes.ia.CenarioDaConversa;
import br.ufg.inf.labsimulacoes.ia.DadosPessoais;
import br.ufg.inf.labsimulacoes.ia.FinalidadeDoConsumo;
import br.ufg.inf.labsimulacoes.ia.MensagemDaConversa;
import br.ufg.inf.labsimulacoes.ia.PedidoDeFala;
import br.ufg.inf.labsimulacoes.ia.RespostaDoPersonagem;
import br.ufg.inf.labsimulacoes.ia.ResultadoDaModeracao;
import br.ufg.inf.labsimulacoes.ia.TextoComDadoPessoal;
import br.ufg.inf.labsimulacoes.ia.TipoDeDadoPessoal;
import br.ufg.inf.labsimulacoes.sessoes.aplicacao.EtapasDaConversa.Etapa;
import br.ufg.inf.labsimulacoes.sessoes.aplicacao.EtapasDaConversa.EtapaEmAndamento;
import br.ufg.inf.labsimulacoes.sessoes.dominio.EstadoDaSessao;
import br.ufg.inf.labsimulacoes.sessoes.dominio.EstadosDasSessoes;
import br.ufg.inf.labsimulacoes.sessoes.dominio.MensagemExibida;
import br.ufg.inf.labsimulacoes.sessoes.dominio.MotivoDaPausa;
import br.ufg.inf.labsimulacoes.sessoes.dominio.MudancaNaSessao;
import br.ufg.inf.labsimulacoes.sessoes.dominio.PerguntaBloqueada;
import br.ufg.inf.labsimulacoes.sessoes.dominio.PerguntaLongaDemais;
import br.ufg.inf.labsimulacoes.sessoes.dominio.RespostaEmAndamento;
import br.ufg.inf.labsimulacoes.sessoes.dominio.Sessao;
import br.ufg.inf.labsimulacoes.sessoes.dominio.SessaoForaDoEstado;
import br.ufg.inf.labsimulacoes.sessoes.dominio.SessaoNaoEncontrada;
import br.ufg.inf.labsimulacoes.sessoes.dominio.Sessoes;
import br.ufg.inf.labsimulacoes.sessoes.dominio.StatusDaSessao;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicReference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * O professor digita a pergunta da turma e o personagem responde em frases moderadas (RF-16, RF-22,
 * Stack, seção 5, fluxo de uma pergunta). Só o professor que iniciou a sessão conversa nela (RN-10,
 * RN-12).
 *
 * <p>São dois passos, para a tela receber a resposta por SSE: {@link #enviarPergunta} modera e grava a
 * pergunta e {@link #responderPendente} gera a resposta da pergunta que ficou pendente. Nenhuma chamada
 * ao provedor fica dentro de uma transação: a moderação da pergunta vem antes da transação que grava, e
 * a resposta é gravada no fim, numa transação curta.
 *
 * <p>Quando o filtro bloqueia a pergunta ou uma frase da resposta (RN-20), nada do conteúdo bloqueado é
 * exibido, a sessão pausa com o motivo {@link MotivoDaPausa#CONTEUDO_BLOQUEADO} e sai o evento
 * {@link ConteudoBloqueado}, que abre o caso na fila do curador. Quem retoma é o professor.
 */
@Service
@PreAuthorize("hasRole('PROFESSOR')")
public class ConversaDaSessao {

    private static final Logger LOG = LoggerFactory.getLogger(ConversaDaSessao.class);

    /**
     * Quanto o canal novo espera a resposta do canal anterior terminar: o mesmo tempo que o canal
     * anterior tinha para ela. O canal novo soma esta espera ao seu próprio prazo, para que uma resposta
     * gerada depois da espera ainda tenha o prazo inteiro (ConversaController).
     */
    public static final Duration ESPERA_PELA_OUTRA_RESPOSTA = Duration.ofSeconds(60);

    private static final Duration INTERVALO_DA_ESPERA = Duration.ofMillis(200);

    private final Sessoes sessoes;
    private final EstadosDasSessoes estados;
    private final LeituraDaSessao leitura;
    private final CenariosAprovados cenarios;
    private final AdaptadorDeIa adaptador;
    private final TransactionTemplate transacao;
    private final Relogio relogio;
    private final ApplicationEventPublisher eventos;
    private final EtapasDaConversa etapas;
    private final BloqueioDeDadosPessoais dadosPessoais;
    private final LimiteDeTempo limiteDeTempo;
    private final CotaDePerguntas cota;

    /**
     * Sessões em que o personagem está respondendo agora, com a marca de quem responde, para uma
     * resposta só liberar a sua vez. Fica em memória porque a aplicação roda numa instância só (Stack,
     * seção 4); com mais de uma, precisaria ir para o Redis.
     */
    private final ConcurrentMap<Long, Object> respondendo = new ConcurrentHashMap<>();

    ConversaDaSessao(
            Sessoes sessoes,
            EstadosDasSessoes estados,
            LeituraDaSessao leitura,
            CenariosAprovados cenarios,
            AdaptadorDeIa adaptador,
            TransactionTemplate transacao,
            Relogio relogio,
            ApplicationEventPublisher eventos,
            EtapasDaConversa etapas,
            BloqueioDeDadosPessoais dadosPessoais,
            LimiteDeTempo limiteDeTempo,
            CotaDePerguntas cota) {
        this.sessoes = sessoes;
        this.estados = estados;
        this.leitura = leitura;
        this.cenarios = cenarios;
        this.adaptador = adaptador;
        this.transacao = transacao;
        this.relogio = relogio;
        this.eventos = eventos;
        this.etapas = etapas;
        this.dadosPessoais = dadosPessoais;
        this.limiteDeTempo = limiteDeTempo;
        this.cota = cota;
    }

    /**
     * Modera a pergunta (RN-20) e a grava com a autoria genérica "Turma" (RN-11), atualizando o estado da
     * sessão no Redis.
     *
     * <p>A sessão é conferida antes da moderação, para não moderar uma pergunta que seria recusada, e de
     * novo depois, já com o lock, porque a moderação é uma chamada externa e o lock não fica preso
     * durante ela. O lock serializa dois envios simultâneos: o segundo já vê a primeira pergunta
     * pendente, e o limite vale mesmo assim (RN-18).
     *
     * <p>Uma pergunta bloqueada não vira mensagem nem chega ao modelo, e não conta no limite. O caso vai
     * ao curador mesmo que a sessão tenha sido pausada ou chegado ao limite durante a moderação: o
     * conteúdo sinalizado nunca é descartado como uma recusa comum (RN-20).
     *
     * <p>Antes da moderação, que já envia o texto ao provedor, a pergunta passa pelo bloqueio de dados
     * pessoais (RN-13). Uma pergunta bloqueada por isso não é gravada, não conta no limite, não pausa a
     * sessão e não abre caso: o professor reescreve.
     *
     * @throws IllegalArgumentException se a pergunta estiver vazia
     * @throws PerguntaLongaDemais se a pergunta passar de {@value PedidoDeFala#TAMANHO_MAXIMO_DA_PERGUNTA}
     *     caracteres
     * @throws br.ufg.inf.labsimulacoes.ia.TextoComDadoPessoal se a pergunta tiver e-mail, telefone, CPF ou
     *     endereço; nada foi enviado ao provedor
     * @throws PerguntaBloqueada se o filtro bloqueou a pergunta; a sessão já foi pausada, se ainda estava
     *     em andamento
     * @throws br.ufg.inf.labsimulacoes.ia.FalhaNoProvedorDeIa se a moderação falhar; nada é gravado
     * @throws br.ufg.inf.labsimulacoes.sessoes.dominio.LimiteDePerguntasAtingido se a turma já fez todas
     *     as perguntas (RN-18)
     * @throws br.ufg.inf.labsimulacoes.cenarios.CotaDePerguntasEsgotada se o professor já fez todas as
     *     perguntas ao personagem da hora, somando as do teste de cenários (RN-38); nada é gravado e a
     *     sessão continua em andamento
     * @throws br.ufg.inf.labsimulacoes.sessoes.dominio.SessaoSemConversa se a sessão for de controle (RF-30);
     *     nada foi enviado ao provedor
     * @throws br.ufg.inf.labsimulacoes.sessoes.dominio.SessaoForaDoEstado se a sessão estiver pausada
     * @throws br.ufg.inf.labsimulacoes.sessoes.dominio.SessaoJaEncerrada se já estiver encerrada (RN-19)
     * @throws br.ufg.inf.labsimulacoes.sessoes.dominio.PerguntaSemResposta se a pergunta anterior ainda
     *     espera a resposta, porque o personagem está respondendo ou o provedor falhou
     */
    public PerguntaRecebida enviarPergunta(long sessaoId, String texto) {
        if (texto == null || texto.isBlank()) {
            throw new IllegalArgumentException("Digite a pergunta da turma");
        }
        String pergunta = texto.strip();
        if (pergunta.length() > PedidoDeFala.TAMANHO_MAXIMO_DA_PERGUNTA) {
            throw new PerguntaLongaDemais(PedidoDeFala.TAMANHO_MAXIMO_DA_PERGUNTA);
        }
        etapas.medir(Etapa.CONFERENCIA_DA_SESSAO, () -> conferirAntesDaModeracao(sessaoId));
        dadosPessoais.exigirSemDadoPessoal(pergunta);
        ResultadoDaModeracao moderacao = adaptador.moderar(pergunta);
        GravacaoDaPergunta gravacao = etapas.medir(Etapa.GRAVACAO_DA_PERGUNTA,
                () -> transacao.execute(status -> gravarPergunta(sessaoId, pergunta, moderacao)));
        if (gravacao.pausadaPeloTempo()) {
            // A pausa já está gravada; a pergunta é recusada como em qualquer pausa (RN-17).
            throw new SessaoForaDoEstado(sessaoId, "enviar pergunta para", StatusDaSessao.PAUSADA);
        }
        if (gravacao.recebida() == null) {
            throw new PerguntaBloqueada(sessaoId);
        }
        return gravacao.recebida();
    }

    /**
     * O professor, o limite de 50 minutos e a própria sessão, antes da moderação. O limite é conferido
     * com o estado lido, e a sessão só é travada se o tempo passou: então ela pausa aqui (RN-17), e a
     * pergunta é recusada como em qualquer pausa.
     */
    private void conferirAntesDaModeracao(long sessaoId) {
        Sessao sessao = leitura.doProfessorLogado(sessoes.buscar(sessaoId), sessaoId);
        EstadoDaSessao estado = leitura.doBanco(sessaoId);
        if (sessao.pausarNoLimiteDeTempo(estado, relogio.agora()).isPresent() && limiteDeTempo.conferir(sessaoId)) {
            sessao = sessoes.buscar(sessaoId).orElseThrow(() -> new SessaoNaoEncontrada(sessaoId));
            estado = leitura.doBanco(sessaoId);
        }
        sessao.aceitarPergunta(estado);
    }

    /**
     * O resultado da gravação, dentro da transação: a pergunta aceita, ou nada se ela foi bloqueada ou se
     * a sessão chegou aos 50 minutos durante a moderação. Nesse último caso a pausa precisa ser
     * confirmada, então a recusa só sai depois da transação.
     */
    private record GravacaoDaPergunta(PerguntaRecebida recebida, boolean pausadaPeloTempo) {}

    private GravacaoDaPergunta gravarPergunta(long sessaoId, String texto, ResultadoDaModeracao moderacao) {
        Sessao sessao = leitura.doProfessorLogado(sessoes.buscarParaAlterar(sessaoId), sessaoId);
        EstadoDaSessao lido = leitura.doBanco(sessaoId);
        // A moderação é uma chamada externa: a sessão pode ter chegado aos 50 minutos enquanto ela rodava.
        Optional<MudancaNaSessao> peloTempo = limiteDeTempo.pausarSeChegou(sessao, lido);
        if (peloTempo.isPresent()) {
            sessao = peloTempo.get().sessao();
            lido = lido.aplicar(peloTempo.get().evento());
        }
        EstadoDaSessao antes = lido;
        Instant agora = relogio.agora();
        if (moderacao.sinalizado()) {
            EstadoDaSessao depois = bloquear(sessao, agora).map(pausa -> antes.aplicar(pausa.evento())).orElse(antes);
            estados.gravar(depois);
            eventos.publishEvent(new ConteudoBloqueado(
                    sessaoId, sessao.versaoId(), ConteudoBloqueado.Origem.PERGUNTA, texto, null,
                    moderacao.categorias(), null, agora));
            return new GravacaoDaPergunta(null, false);
        }
        if (peloTempo.isPresent()) {
            estados.gravar(antes);
            return new GravacaoDaPergunta(null, true);
        }
        sessao.aceitarPergunta(antes);
        // RN-38: conta depois do limite da sessão e só a pergunta aceita, como o RN-18. Se a cota recusar,
        // a transação desfaz tudo e a sessão continua como estava.
        cota.consumir(sessao.professorId());
        var pergunta = new MensagemExibida(MensagemExibida.Autoria.TURMA, texto, agora);
        sessoes.registrarMensagem(sessaoId, pergunta, null);
        EstadoDaSessao depois = antes.registrarMensagem(pergunta);
        estados.gravar(depois);
        return new GravacaoDaPergunta(
                new PerguntaRecebida(pergunta, sessao.perguntasRestantes(depois.perguntasDaTurma())), false);
    }

    /**
     * Gera a resposta do personagem à pergunta pendente e entrega à tela, na ordem, cada frase que a
     * moderação aprovou, enquanto o modelo gera. A resposta completa é gravada com os metadados (RNF-10).
     * O histórico enviado ao modelo começa no último reinício (RN-19), tem até
     * {@link EstadoDaSessao#MENSAGENS_GUARDADAS} mensagens e deixa de fora as perguntas cuja resposta
     * foi bloqueada (RN-20).
     *
     * <p>Se não houver pergunta pendente, porque a tela reconectou depois da resposta, não chama o
     * modelo e devolve vazio. Se o provedor ou a moderação falharem, a pergunta continua pendente e é
     * respondida quando o canal for aberto de novo (RNF-04); até lá, a turma não envia outra. Na falha
     * da moderação, a resposta é consumida até o fim sem exibir mais nada antes de a falha sair, para os
     * metadados terem os tokens consumidos (RNF-13).
     *
     * <p>Se uma frase for bloqueada (RN-20), ela e as seguintes não chegam à tela. A sessão pausa e a
     * pergunta deixa de ficar pendente e o evento {@link ConteudoBloqueado} sai antes de a tela ser
     * avisada; depois disso, o restante da resposta é consumido sem exibir, para os metadados terem os
     * tokens consumidos (RNF-13). Esse consumo não prende a sessão: depois de retomar, a resposta à
     * pergunta seguinte já pode ser gerada. A resposta não é gravada como mensagem, e o evento sai de novo no fim,
     * com os metadados.
     *
     * @return a resposta exibida, ou vazio se não havia pergunta pendente ou se a resposta foi bloqueada
     * @throws br.ufg.inf.labsimulacoes.sessoes.dominio.SessaoForaDoEstado se a sessão estiver pausada
     * @throws br.ufg.inf.labsimulacoes.sessoes.dominio.SessaoJaEncerrada se já estiver encerrada (RN-19)
     * @throws RespostaEmAndamento se outra resposta estiver sendo gerada nesta sessão e ainda não tiver
     *     sido bloqueada
     * @throws br.ufg.inf.labsimulacoes.ia.FalhaNoProvedorDeIa se o provedor ou a moderação falharem antes
     *     de um bloqueio
     * @throws TextoComDadoPessoal se a pergunta pendente tiver um dado pessoal (RN-13); ela já foi descartada,
     *     nada foi enviado ao provedor e a sessão volta a aceitar perguntas
     */
    public Optional<MensagemExibida> responderPendente(long sessaoId, TelaDaResposta tela) {
        EtapaEmAndamento preparo = etapas.iniciar(Etapa.PREPARO_DA_RESPOSTA);
        try {
            return responderPendente(sessaoId, tela, preparo);
        } catch (RespostaEmAndamento e) {
            // Não é falha do preparo: outra resposta desta sessão está sendo gerada, e quem chama espera.
            throw e;
        } catch (RuntimeException e) {
            preparo.falhar(e);
            throw e;
        } finally {
            preparo.parar();
        }
    }

    /**
     * RF-20, RNF-04: o que a tela recebe ao abrir o canal da resposta, também depois de a página ser
     * recarregada ou de a conexão cair no meio da resposta.
     *
     * <ul>
     *   <li>Se outra resposta desta sessão ainda está sendo gerada, porque o canal anterior não terminou,
     *       espera ela acabar, até {@link #ESPERA_PELA_OUTRA_RESPOSTA}.
     *   <li>Se a pergunta continua pendente, responde como {@link #responderPendente}. É o caso da
     *       resposta que não chegou ao fim porque a tela fechou ou o provedor falhou.
     *   <li>Se a pergunta foi respondida enquanto a tela estava fora, entrega a resposta gravada inteira,
     *       sem chamar o modelo de novo.
     *   <li>Se a resposta foi bloqueada nesse meio-tempo, só avisa o bloqueio (RN-20).
     *   <li>Se a pergunta foi descartada por ter um dado pessoal, avisa o dado pessoal, e não o bloqueio
     *       da moderação (RN-13).
     * </ul>
     *
     * @throws RespostaEmAndamento se a outra resposta não terminar a tempo
     * @throws br.ufg.inf.labsimulacoes.ia.FalhaNoProvedorDeIa como em {@link #responderPendente}
     * @throws TextoComDadoPessoal como em {@link #responderPendente}, e também ao reabrir o canal de uma
     *     pergunta já descartada por isso; nada vai ao provedor nem conta de novo na métrica
     */
    public void entregarResposta(long sessaoId, TelaDaResposta tela) {
        leitura.doProfessorLogado(sessoes.buscar(sessaoId), sessaoId);
        Instant prazo = Instant.now().plus(ESPERA_PELA_OUTRA_RESPOSTA);
        while (true) {
            try {
                if (!respondendo.containsKey(sessaoId)) {
                    EstadoDaSessao estado = leitura.doBanco(sessaoId);
                    if (estado.perguntaPendente().isEmpty()) {
                        entregarDesfecho(estado, tela);
                        return;
                    }
                    responderPendente(sessaoId, tela);
                    return;
                }
            } catch (RespostaEmAndamento e) {
                // Outro canal começou a responder entre a conferência e o pedido: espera como antes.
            }
            if (Instant.now().isAfter(prazo)) {
                throw new RespostaEmAndamento(sessaoId);
            }
            esperar();
        }
    }

    /**
     * A pergunta da tela já teve o seu desfecho: a resposta gravada, o bloqueio dela ou o descarte por
     * dado pessoal. O descarte é marcado como o bloqueio da resposta, então o texto é conferido de novo
     * para a tela não mostrar o aviso da moderação. A conferência é pelos padrões, sem a métrica, que já
     * contou o bloqueio no descarte.
     */
    private static void entregarDesfecho(EstadoDaSessao estado, TelaDaResposta tela) {
        if (estado.ultimasMensagens().isEmpty()) {
            return;
        }
        MensagemExibida ultima = estado.ultimasMensagens().getLast();
        if (ultima.autoria() == MensagemExibida.Autoria.IA) {
            tela.exibir(ultima.texto());
        } else if (ultima.respostaBloqueada()) {
            Optional<TipoDeDadoPessoal> dadoPessoal = DadosPessoais.procurar(ultima.texto());
            if (dadoPessoal.isPresent()) {
                throw new TextoComDadoPessoal(dadoPessoal.get());
            }
            tela.bloquear();
        }
    }

    private static void esperar() {
        try {
            Thread.sleep(INTERVALO_DA_ESPERA);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("A espera pela outra resposta foi interrompida", e);
        }
    }

    /** O preparo para quando o pedido vai ao adaptador, ou antes, se não houver o que responder. */
    private Optional<MensagemExibida> responderPendente(long sessaoId, TelaDaResposta tela, EtapaEmAndamento preparo) {
        Sessao sessao = leitura.doProfessorLogado(sessoes.buscar(sessaoId), sessaoId);
        Object vez = new Object();
        if (respondendo.putIfAbsent(sessaoId, vez) != null) {
            throw new RespostaEmAndamento(sessaoId);
        }
        try {
            EstadoDaSessao estado = leitura.doBanco(sessaoId);
            Optional<MensagemExibida> pendente = estado.perguntaPendente();
            if (pendente.isEmpty()) {
                return Optional.empty();
            }
            sessao.aceitarResposta();
            MensagemExibida pergunta = pendente.get();
            descartarSeTiverDadoPessoal(sessaoId, pergunta);
            PedidoDeFala pedido = pedido(sessao, estado, pergunta);
            preparo.parar();
            AtomicReference<ConteudoBloqueado> bloqueado = new AtomicReference<>();
            var moderacao = new ModeracaoDaResposta(adaptador, etapas, tela::exibir, bloqueio -> {
                bloqueado.set(pausarPorBloqueioDaResposta(sessaoId, pergunta, bloqueio));
                // O restante só serve aos metadados: a sessão fica livre para a próxima resposta.
                respondendo.remove(sessaoId, vez);
                avisarBloqueio(tela, sessaoId);
            });

            RespostaDoPersonagem resposta;
            try {
                resposta = adaptador.responder(pedido, moderacao::receber);
                moderacao.terminar();
            } catch (RuntimeException e) {
                if (bloqueado.get() == null) {
                    throw e;
                }
                // A tela já foi avisada, a sessão está pausada e o caso, aberto: ele fica sem os metadados.
                LOG.warn("O provedor falhou depois do bloqueio na sessão {}", sessaoId, e);
                return Optional.empty();
            }

            if (moderacao.falha().isPresent()) {
                throw moderacao.falha().get();
            }
            if (bloqueado.get() != null) {
                ConteudoBloqueado comMetadados = bloqueado.get().comMetadados(resposta.metadadosId());
                transacao.executeWithoutResult(status -> eventos.publishEvent(comMetadados));
                return Optional.empty();
            }
            var exibida = new MensagemExibida(MensagemExibida.Autoria.IA, resposta.texto(), relogio.agora());
            etapas.medir(Etapa.GRAVACAO_DA_RESPOSTA,
                    () -> transacao.executeWithoutResult(status -> gravarResposta(sessaoId, exibida, resposta.metadadosId())));
            return Optional.of(exibida);
        } finally {
            respondendo.remove(sessaoId, vez);
        }
    }

    /**
     * Segunda barreira do RN-13 para uma pergunta que já ficou pendente com dado pessoal, como uma gravada
     * antes do bloqueio existir: ela deixa de esperar resposta, como no bloqueio da resposta, mas sem
     * pausar a sessão nem abrir caso. A conferência vem antes do adaptador, e sem a pendente a próxima
     * abertura do canal só fecha, então o bloqueio conta uma vez na métrica, e não uma por tentativa.
     *
     * @throws TextoComDadoPessoal depois de descartar a pendente
     */
    private void descartarSeTiverDadoPessoal(long sessaoId, MensagemExibida pergunta) {
        try {
            dadosPessoais.exigirSemDadoPessoal(pergunta.texto());
        } catch (TextoComDadoPessoal erro) {
            transacao.executeWithoutResult(status -> {
                sessoes.buscarParaAlterar(sessaoId).orElseThrow(() -> new SessaoNaoEncontrada(sessaoId));
                sessoes.marcarRespostaBloqueada(sessaoId, pergunta);
                estados.gravar(leitura.doBanco(sessaoId));
            });
            throw erro;
        }
    }

    /**
     * Pausa a sessão, tira a pergunta da espera e publica o {@link ConteudoBloqueado}, numa transação
     * própria, antes de a tela saber do bloqueio. Com o evento na mesma transação da pausa, o registro de
     * publicação garante o caso do curador mesmo que a aplicação pare antes do fim da resposta. Se a
     * sessão já tiver sido pausada ou encerrada durante a resposta, ela fica como está.
     *
     * @return o evento publicado, ainda sem os metadados da resposta
     */
    private ConteudoBloqueado pausarPorBloqueioDaResposta(
            long sessaoId, MensagemExibida pergunta, ModeracaoDaResposta.Bloqueio bloqueio) {
        return transacao.execute(status -> {
            Sessao sessao = sessoes.buscarParaAlterar(sessaoId).orElseThrow(() -> new SessaoNaoEncontrada(sessaoId));
            Instant agora = relogio.agora();
            sessoes.marcarRespostaBloqueada(sessaoId, pergunta);
            bloquear(sessao, agora);
            estados.gravar(leitura.doBanco(sessaoId));
            var evento = new ConteudoBloqueado(
                    sessaoId, sessao.versaoId(), ConteudoBloqueado.Origem.RESPOSTA, pergunta.texto(), bloqueio.frase(),
                    bloqueio.categorias(), null, agora);
            eventos.publishEvent(evento);
            return evento;
        });
    }

    /**
     * RN-20: pausa a sessão se ela ainda estiver em andamento ({@link Sessao#bloquearConteudo}).
     *
     * @return a pausa gravada, ou vazio se a sessão não estava em andamento
     */
    private Optional<MudancaNaSessao> bloquear(Sessao sessao, Instant em) {
        Optional<MudancaNaSessao> pausa = sessao.bloquearConteudo(em);
        pausa.ifPresent(mudanca -> {
            sessoes.salvar(mudanca.sessao());
            sessoes.registrar(sessao.id(), mudanca.evento());
        });
        return pausa;
    }

    /** A tela que fechou não impede o resto: o stream continua para os tokens serem gravados. */
    private static void avisarBloqueio(TelaDaResposta tela, long sessaoId) {
        try {
            tela.bloquear();
        } catch (RuntimeException e) {
            LOG.info("Não deu para avisar a tela da sessão {} sobre o bloqueio", sessaoId, e);
        }
    }

    /**
     * A resposta já apareceu na tela, então é gravada mesmo que a sessão tenha sido pausada ou encerrada
     * durante o streaming: toda fala exibida em sala precisa do seu registro (RNF-10).
     *
     * <p>Se a sessão foi encerrada enquanto a resposta chegava, os contadores já foram gravados sem ela: a
     * resposta soma 1 em respostas_ia, na mesma transação e com a sessão travada, para o contador continuar igual
     * às respostas gravadas (RF-29). A sessão encerrada antes do RF-29, sem contadores, fica sem eles.
     */
    private void gravarResposta(long sessaoId, MensagemExibida resposta, long metadadosId) {
        Sessao sessao = sessoes.buscarParaAlterar(sessaoId).orElseThrow(() -> new SessaoNaoEncontrada(sessaoId));
        sessoes.registrarMensagem(sessaoId, resposta, metadadosId);
        if (sessao.status() == StatusDaSessao.ENCERRADA && sessoes.somarRespostaDepoisDoEncerramento(sessaoId)) {
            // RF-31: o retrato novo vai às métricas na mesma transação; sem contadores, nada mudou e nada sai.
            eventos.publishEvent(EventosDaSessao.atualizacao(sessoes, sessaoId, relogio.agora()));
        }
        estados.gravar(leitura.doBanco(sessaoId));
    }

    private PedidoDeFala pedido(Sessao sessao, EstadoDaSessao estado, MensagemExibida pendente) {
        VersaoAprovada versao = cenarios.versaoAprovada(sessao.versaoId())
                .orElseThrow(() -> new IllegalStateException(
                        "A versão " + sessao.versaoId() + " da sessão " + sessao.id() + " não está aprovada"));
        List<MensagemDaConversa> historico = estado.historicoParaOModelo().stream()
                .map(ConversaDaSessao::paraConversa)
                .toList();
        // RNF-13: o consumo fica ligado à sessão, para somar o custo dela, mesmo que a resposta seja
        // bloqueada ou venha vazia e não vire mensagem.
        return new PedidoDeFala(
                paraCenario(versao), historico, pendente.texto(), FinalidadeDoConsumo.FALA_EM_SALA, sessao.id());
    }

    private static MensagemDaConversa paraConversa(MensagemExibida mensagem) {
        MensagemDaConversa.Autor autor = switch (mensagem.autoria()) {
            case TURMA -> MensagemDaConversa.Autor.TURMA;
            case IA -> MensagemDaConversa.Autor.PERSONAGEM;
        };
        return new MensagemDaConversa(autor, mensagem.texto());
    }

    private static CenarioDaConversa paraCenario(VersaoAprovada versao) {
        return new CenarioDaConversa(
                versao.titulo(),
                versao.personagem(),
                versao.papelDaIa(),
                versao.contexto(),
                versao.objetivos(),
                versao.limitesDeAssunto(),
                versao.fontes(),
                versao.componente(),
                versao.ano(),
                versao.habilidades(),
                versao.faixaEtaria());
    }
}
