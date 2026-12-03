package br.ufg.inf.labsimulacoes.metricas.dominio;

/**
 * Quanto dos indicadores pode ser mostrado (RF-31, RN-31; decisão provisória, a confirmar pelo grupo). A visão
 * completa mostra todo conjunto, até o vazio. A restrita só mostra os números de um conjunto com um mínimo de sessões
 * nas métricas, para um filtro estreito (uma turma num dia, por exemplo) não mostrar os números de uma aula só; abaixo
 * dele, devolve {@link Medicao.Insuficiente}, sem nenhum número.
 *
 * <p>Contam as sessões que entram nas métricas ({@link SessaoMedida#entraNasMetricas()}, RN-28), dos dois tipos. Na
 * comparação com a aula expositiva (RN-30), o mínimo vale para cada lado: a RN-30 pede ao menos uma sessão de cada
 * tipo para a comparação existir, e a visão restrita pede o mínimo em cada um para mostrá-la.
 *
 * <p>Limite conhecido: o mínimo não impede que a diferença entre duas consultas, como dois períodos que diferem por
 * um dia, revele os números de poucas sessões. É um risco aceito na POC.
 */
public final class VisaoDasMetricas {

    private static final VisaoDasMetricas COMPLETA = new VisaoDasMetricas(0);

    /** Zero na visão completa, que não tem mínimo. */
    private final int minimoDeSessoes;

    private VisaoDasMetricas(int minimoDeSessoes) {
        this.minimoDeSessoes = minimoDeSessoes;
    }

    /** Mostra os números de todo conjunto, até o vazio. */
    public static VisaoDasMetricas completa() {
        return COMPLETA;
    }

    /**
     * Mostra os números só do conjunto com ao menos este número de sessões nas métricas.
     *
     * @throws IllegalArgumentException se o mínimo for menor que 1
     */
    public static VisaoDasMetricas restrita(int minimoDeSessoes) {
        if (minimoDeSessoes < 1) {
            throw new IllegalArgumentException("O mínimo de sessões é de 1 em diante, e veio " + minimoDeSessoes);
        }
        return new VisaoDasMetricas(minimoDeSessoes);
    }

    /** Os indicadores de um conjunto, como o total do filtro ou um grupo do recorte. */
    public Medicao<Indicadores> doConjunto(Indicadores indicadores) {
        int sessoes = indicadores.simulacao().engajamento().sessoes() + indicadores.controle().engajamento().sessoes();
        return conforme(sessoes, indicadores);
    }

    /** A comparação de um grupo (RN-30): o mínimo vale para o lado com menos sessões. */
    public Medicao<ComparacaoComAulaExpositiva> daComparacao(ComparacaoComAulaExpositiva comparacao) {
        int menorLado = Math.min(comparacao.simulacao().sessoes(), comparacao.controle().sessoes());
        return conforme(menorLado, comparacao);
    }

    private <T> Medicao<T> conforme(int sessoes, T valor) {
        return sessoes < minimoDeSessoes ? new Medicao.Insuficiente<>(minimoDeSessoes) : new Medicao.Disponivel<>(valor);
    }
}
