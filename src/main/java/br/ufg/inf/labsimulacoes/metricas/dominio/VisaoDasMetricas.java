package br.ufg.inf.labsimulacoes.metricas.dominio;

import java.util.List;

/**
 * Quanto dos indicadores pode ser mostrado (RF-31, RN-31; decisão provisória, a confirmar pelo grupo). A visão
 * completa mostra todo conjunto, até o vazio. A restrita só mostra os números de um conjunto com um mínimo de sessões
 * nas métricas, para um filtro estreito (uma turma num dia, por exemplo) não mostrar os números de uma aula só; abaixo
 * dele, devolve {@link Medicao.Insuficiente}, sem nenhum número.
 *
 * <p>Os indicadores trazem a simulação e a aula expositiva separadas, e o quiz de cada tipo só soma as sessões que o
 * registraram. Por isso o mínimo vale para cada parte que existe, e não para a soma: em cada tipo, as sessões que
 * entram nas métricas ({@link SessaoMedida#entraNasMetricas()}, RN-28), as que têm os contadores (uso e taxa de erros)
 * e as que registraram o quiz precisam ser nenhuma ou pelo menos o mínimo, e ao menos um tipo precisa do mínimo. Uma
 * parte entre 1 e o mínimo deixa o conjunto inteiro insuficiente: o formato dos indicadores não esconde uma parte só.
 * Por isso, poucas aulas expositivas num conjunto de muitas simulações o deixam insuficiente; a simulação e a aula
 * expositiva se veem lado a lado na comparação.
 *
 * <p>Na comparação com a aula expositiva (RN-30), o mínimo vale para cada lado: a RN-30 pede ao menos uma sessão de
 * cada tipo para a comparação existir, e a visão restrita pede o mínimo em cada um para mostrá-la. Cada lado só tem
 * sessões com nota e com o quiz, então o quiz já está coberto.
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

    /**
     * Os indicadores de um conjunto, como o total do filtro ou um grupo do recorte: disponíveis só se, em cada tipo, as
     * sessões nas métricas, as com contadores e as com quiz forem nenhuma ou pelo menos o mínimo, e algum tipo tiver o
     * mínimo. Na visão completa, o mínimo é zero e tudo fica disponível.
     */
    public Medicao<Indicadores> doConjunto(Indicadores indicadores) {
        boolean algumTipoComOMinimo = false;
        for (IndicadoresDoTipo tipo : List.of(indicadores.simulacao(), indicadores.controle())) {
            int sessoes = tipo.engajamento().sessoes();
            if (abaixoDoMinimo(sessoes) || abaixoDoMinimo(tipo.uso().sessoes()) || abaixoDoMinimo(tipo.quiz().sessoes())) {
                return new Medicao.Insuficiente<>(minimoDeSessoes);
            }
            algumTipoComOMinimo |= sessoes >= minimoDeSessoes;
        }
        return algumTipoComOMinimo ? new Medicao.Disponivel<>(indicadores) : new Medicao.Insuficiente<>(minimoDeSessoes);
    }

    /** A comparação de um grupo (RN-30): o mínimo vale para o lado com menos sessões. */
    public Medicao<ComparacaoComAulaExpositiva> daComparacao(ComparacaoComAulaExpositiva comparacao) {
        int menorLado = Math.min(comparacao.simulacao().sessoes(), comparacao.controle().sessoes());
        return conforme(menorLado, comparacao);
    }

    /** Uma parte que existe, mas com sessões de menos para ser mostrada. */
    private boolean abaixoDoMinimo(int sessoes) {
        return sessoes > 0 && sessoes < minimoDeSessoes;
    }

    private <T> Medicao<T> conforme(int sessoes, T valor) {
        return sessoes < minimoDeSessoes ? new Medicao.Insuficiente<>(minimoDeSessoes) : new Medicao.Disponivel<>(valor);
    }
}
