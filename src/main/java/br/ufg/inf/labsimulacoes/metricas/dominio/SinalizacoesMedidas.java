package br.ufg.inf.labsimulacoes.metricas.dominio;

/**
 * Porta de persistência das sinalizações que a taxa de erros mede (RN-29). A implementação fica na infraestrutura.
 *
 * <p>O registro e a triagem chegam por eventos diferentes, em qualquer ordem e ao menos uma vez cada. As duas
 * gravações são por upsert na chave da sinalização, sem contar nada: as duas ordens terminam na mesma linha, e a
 * reentrega não a muda.
 */
public interface SinalizacoesMedidas {

    /**
     * Guarda a sessão e o momento do registro. Cria a sinalização pendente se a triagem ainda não chegou, mas nunca
     * mexe na situação, na gravidade nem na data da triagem de uma já triada.
     *
     * @return {@code true} se a linha mudou
     */
    boolean registrar(RegistroDaSinalizacao registro);

    /**
     * Guarda a decisão, a gravidade final e o momento da triagem. Cria a sinalização se o registro ainda não chegou,
     * ainda sem a sessão. A triagem acontece uma vez só; se chegarem duas diferentes, vale a mais nova, e uma
     * sinalização triada nunca volta a pendente.
     *
     * @return {@code true} se a linha mudou
     */
    boolean triar(TriagemDaSinalizacao triagem);
}
