package br.ufg.inf.labsimulacoes.sessoes.dominio;

import java.util.List;
import java.util.Optional;

/** Porta de persistência das sessões no PostgreSQL, a fonte da verdade (Stack, seção 5). */
public interface Sessoes {

    Optional<Sessao> buscar(long id);

    /** Trava a sessão até o fim da transação, para dois controles simultâneos não se sobreporem. */
    Optional<Sessao> buscarParaAlterar(long id);

    /** RN-10: só conta a sessão com status Em andamento; pausada e encerrada não contam. */
    boolean temSessaoEmAndamento(long turmaId);

    /**
     * RN-25: as sessões em andamento de um cenário, em qualquer versão: a sessão fica ligada à versão com que
     * começou (RN-08), e a suspensão é do cenário. Em ordem de id.
     */
    List<Long> emAndamentoDoCenario(long cenarioId);

    /**
     * Grava a sessão nova ou a mudança de estado.
     *
     * @throws TurmaComSessaoEmAndamento se o índice único do RN-10 recusar, quando duas sessões são
     *     iniciadas ou retomadas na mesma turma ao mesmo tempo
     */
    Sessao salvar(Sessao sessao);

    /**
     * RF-29, RN-28: grava o encerramento num único comando: o status, a data, a nota da participação e os
     * contadores. Quem chama já travou a sessão ({@link #buscarParaAlterar}) e está na transação do encerramento.
     *
     * @param encerrada a sessão já encerrada
     * @param registro a nota, se houver, e os contadores calculados com a sessão travada
     */
    void registrarEncerramento(Sessao encerrada, RegistroDoEncerramento registro);

    /**
     * O que foi gravado no encerramento, para o resumo da sessão: a nota, se houver, e os contadores, como estão
     * no banco, inclusive a resposta somada depois do encerramento. Vazio se a sessão não existir, ainda não foi
     * encerrada ou foi encerrada antes do RF-29, sem contadores.
     */
    Optional<RegistroDoEncerramento> registroDoEncerramento(long sessaoId);

    /** As respostas do personagem gravadas na sessão, contadas no banco: as bloqueadas não são gravadas. */
    int contarRespostasDaIa(long sessaoId);

    /**
     * A resposta do personagem que terminou de chegar depois do encerramento soma 1 em respostas_ia, para o
     * contador continuar igual às respostas gravadas (Stack, seção 6). Só soma na sessão encerrada que tem os
     * contadores: a encerrada antes do RF-29 continua sem eles, e não ganha uma contagem solta. Quem chama já
     * travou a sessão.
     *
     * @return se o contador foi somado
     */
    boolean somarRespostaDepoisDoEncerramento(long sessaoId);

    /**
     * RN-30: as sessões encerradas, de qualquer tipo, com o que a comparação com a aula expositiva precisa saber:
     * se têm a nota da participação e a contagem do quiz registradas. Em ordem de id.
     */
    List<SessaoComparavel> encerradasParaComparacao();

    /** Grava pausa, retomada ou reinício em evento_sessao. */
    void registrar(long sessaoId, EventoDaSessao evento);

    /**
     * Grava uma pergunta da turma ou uma resposta da IA, com a autoria genérica (RN-11) e o horário da
     * mensagem, que vem da aplicação.
     *
     * @param respostaIaMetaId metadados da resposta em resposta_ia_meta (RNF-10); obrigatório na resposta
     *     da IA e ausente na pergunta da turma
     */
    void registrarMensagem(long sessaoId, MensagemExibida mensagem, Long respostaIaMetaId);

    /**
     * Marca a pergunta da turma cuja resposta foi bloqueada (RN-20). A pergunta é a que estava sendo
     * respondida, e não a última da sessão: se a sessão for reiniciada durante a resposta, outra pergunta
     * pode entrar antes do bloqueio (RN-19). Ela é achada pelo texto e pelo horário com que foi lida do
     * banco; se houver duas iguais, vale a de maior id.
     *
     * @param pergunta a pergunta pendente, como veio de {@link #historico}
     * @return se a pergunta foi encontrada e marcada
     */
    boolean marcarRespostaBloqueada(long sessaoId, MensagemExibida pergunta);

    /** Tudo o que reconstrói o estado quente da sessão, com até {@code mensagens} mensagens. */
    Optional<HistoricoDaSessao> historico(long sessaoId, int mensagens);
}
