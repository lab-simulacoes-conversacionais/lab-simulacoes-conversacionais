package br.ufg.inf.labsimulacoes.sessoes.dominio;

import java.util.List;
import java.util.function.Supplier;

/**
 * Porta da retenção das conversas no PostgreSQL (RN-33, RNF-15). Só as mensagens são apagadas: a sessão, com os
 * contadores das métricas, os eventos da sessão, os metadados das respostas, as sinalizações e as versões dos
 * cenários continuam (Stack, seção 6).
 *
 * <p>Todos os métodos rodam na transação de uma execução da retenção.
 */
public interface ExclusaoDasConversas {

    /**
     * Trava a retenção até o fim da transação, para duas instâncias não rodarem ao mesmo tempo. Não espera: se
     * outra execução estiver em curso, devolve {@code false} na hora.
     *
     * @return se esta execução ficou com a trava
     * @throws RuntimeException fora de uma transação, em que a trava se soltaria logo em seguida
     */
    boolean travarExecucao();

    /**
     * Roda o trabalho de uma sessão num savepoint da transação da retenção. Se ele lançar uma exceção, só o que ele
     * gravou é desfeito, a transação continua usável para as outras sessões, e a exceção segue para quem chamou,
     * possivelmente traduzida para uma exceção de acesso a dados, como as outras desta porta.
     *
     * @return o que o trabalho devolveu
     * @throws RuntimeException fora de uma transação
     */
    <T> T isolado(Supplier<T> trabalho);

    /**
     * Ids das sessões que a retenção ainda precisa conferir: as abertas, que podem ter ficado esquecidas, e as
     * encerradas que têm mensagens ou estão sem algum dos contadores do RF-29, como as encerradas antes dele; em
     * ordem de id.
     */
    List<Long> sessoesAConferir();

    /**
     * Grava os quatro contadores juntos na sessão encerrada que está sem algum deles. A nota da participação não muda.
     *
     * @return se a sessão foi alterada; {@code false} se ela já tinha os contadores ou não está encerrada
     */
    boolean completarContadores(long sessaoId, RegistroDoEncerramento registro);

    /**
     * Apaga as mensagens da sessão que {@link Sessao#conversaPodeSerApagada} liberou. O banco confere de novo que ela
     * está encerrada e com os quatro contadores, para as métricas nunca se perderem junto com as mensagens.
     *
     * @return quantas mensagens foram apagadas; zero se a sessão estiver aberta ou sem algum contador
     */
    int apagarMensagens(long sessaoId);

    /** RNF-15: grava a execução em execucao_retencao. */
    void registrar(ExecucaoDaRetencao execucao);
}
