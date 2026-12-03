package br.ufg.inf.labsimulacoes.metricas.dominio;

/** O tipo da sessão medida, com os mesmos valores do evento SessaoEncerrada (RF-30). */
public enum TipoDaSessao {
    /** A aula com o personagem simulado pela IA. */
    SIMULACAO,
    /** A aula expositiva, sem simulação, com o mesmo quiz (RF-30, RN-30). */
    CONTROLE
}
