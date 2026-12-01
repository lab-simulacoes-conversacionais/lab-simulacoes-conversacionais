package br.ufg.inf.labsimulacoes.cenarios.dominio;

/** O rascunho não pode receber o quiz sugerido pela IA agora (RF-27, RN-04). A mensagem diz o motivo. */
public class SugestaoDeQuizNaoPermitida extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public SugestaoDeQuizNaoPermitida(String motivo) {
        super(motivo);
    }
}
