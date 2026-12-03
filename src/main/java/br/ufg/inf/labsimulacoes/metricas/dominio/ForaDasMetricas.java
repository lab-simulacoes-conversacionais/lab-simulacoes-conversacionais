package br.ufg.inf.labsimulacoes.metricas.dominio;

/**
 * O que ficou fora dos indicadores, para nada sumir em silêncio. Os motivos não se sobrepõem: a sessão sem nota
 * conta só aqui, mesmo que também esteja sem contadores, porque a RN-28 vem primeiro.
 *
 * @param sessoesSemNota as sessões encerradas sem a participação da turma, fora de todos os indicadores (RN-28)
 * @param confirmadasDasSessoesSemNota as sinalizações confirmadas, moderadas e graves, dessas sessões
 * @param sessoesSemContadores as sessões com nota e sem os contadores do encerramento, fora do uso e da taxa de
 *     erros; nada é estimado no lugar deles
 * @param confirmadasDasSessoesSemContadores as sinalizações confirmadas, moderadas e graves, dessas sessões
 * @param sinalizacoesSemSessao as sinalizações confirmadas, moderadas e graves, cuja sessão não é mais conhecida
 * @param confirmadasDeSessoesAindaNaoMedidas as sinalizações confirmadas, moderadas e graves, de sessões que ainda não
 *     chegaram às métricas: sessões ainda não encerradas, em andamento ou abandonadas, ou com o encerramento ainda não
 *     processado. A abandonada fica aberta até o professor encerrá-la ou até a retenção encerrá-la como esquecida, o
 *     que só acontece depois do fim da POC e do prazo da RN-33; até lá, as sinalizações dela ficam aqui. Quando a
 *     sessão chega às métricas, entram na taxa ou, se ela ficou sem nota, nas da sessão sem nota
 */
public record ForaDasMetricas(
        int sessoesSemNota,
        long confirmadasDasSessoesSemNota,
        int sessoesSemContadores,
        long confirmadasDasSessoesSemContadores,
        long sinalizacoesSemSessao,
        long confirmadasDeSessoesAindaNaoMedidas) {

    public ForaDasMetricas {
        if (sessoesSemNota < 0 || confirmadasDasSessoesSemNota < 0 || sessoesSemContadores < 0
                || confirmadasDasSessoesSemContadores < 0 || sinalizacoesSemSessao < 0
                || confirmadasDeSessoesAindaNaoMedidas < 0) {
            throw new IllegalArgumentException("As contagens do que ficou fora não podem ser negativas");
        }
    }

    public static ForaDasMetricas nada() {
        return new ForaDasMetricas(0, 0, 0, 0, 0, 0);
    }
}
