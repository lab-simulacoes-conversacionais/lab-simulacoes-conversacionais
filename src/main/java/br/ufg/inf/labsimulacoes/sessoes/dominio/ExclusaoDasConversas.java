package br.ufg.inf.labsimulacoes.sessoes.dominio;

import java.util.List;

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

    /** Ids das sessões encerradas sem algum dos contadores do RF-29, como as encerradas antes dele; em ordem de id. */
    List<Long> encerradasSemContadores();

    /**
     * Grava os quatro contadores juntos na sessão encerrada que está sem algum deles. A nota da participação não muda.
     *
     * @return se a sessão foi alterada; {@code false} se ela já tinha os contadores ou não está encerrada
     */
    boolean completarContadores(long sessaoId, RegistroDoEncerramento registro);

    /**
     * Apaga as mensagens das sessões encerradas que têm os quatro contadores. As das sessões abertas ficam até elas
     * serem encerradas, e as de uma encerrada ainda sem contadores, até eles serem calculados.
     *
     * @return quantas mensagens foram apagadas
     */
    int apagarMensagensDasEncerradas();

    /** RNF-15: grava a execução em execucao_retencao. */
    void registrar(ExecucaoDaRetencao execucao);
}
