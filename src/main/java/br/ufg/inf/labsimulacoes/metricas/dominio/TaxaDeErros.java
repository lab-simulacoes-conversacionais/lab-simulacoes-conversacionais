package br.ufg.inf.labsimulacoes.metricas.dominio;

/**
 * RN-29: as sinalizações confirmadas, moderadas e graves, sobre as respostas da IA. As respostas vêm dos contadores
 * gravados na sessão, e não das mensagens, para a taxa continuar a mesma depois da exclusão das conversas (RN-33).
 *
 * @param confirmadas as sinalizações confirmadas com gravidade final moderada ou grave
 * @param respostasDaIa a soma das respostas do personagem nas mesmas sessões
 * @param pendentes as sinalizações dessas sessões ainda sem triagem; quando forem triadas, a taxa pode mudar
 */
public record TaxaDeErros(long confirmadas, long respostasDaIa, long pendentes) {

    public TaxaDeErros {
        if (confirmadas < 0 || respostasDaIa < 0 || pendentes < 0) {
            throw new IllegalArgumentException("A taxa de erros não tem termos negativos");
        }
    }

    public static TaxaDeErros vazia() {
        return new TaxaDeErros(0, 0, 0);
    }

    /** Confirmadas ÷ respostas; vazia sem nenhuma resposta da IA, e não zero. */
    public Razao taxa() {
        return new Razao(confirmadas, respostasDaIa);
    }
}
