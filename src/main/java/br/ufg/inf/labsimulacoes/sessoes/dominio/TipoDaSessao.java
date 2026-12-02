package br.ufg.inf.labsimulacoes.sessoes.dominio;

/**
 * O que acontece na sessão (RF-30, RN-30). O tipo é escolhido no início e não muda.
 */
public enum TipoDaSessao {

    /** A aula com o personagem simulado pela IA (RF-14). */
    SIMULACAO,

    /** A aula expositiva, sem simulação, que aplica o mesmo quiz para comparação (RF-30). */
    CONTROLE
}
