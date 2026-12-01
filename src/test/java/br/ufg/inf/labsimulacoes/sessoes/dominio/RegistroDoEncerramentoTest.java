package br.ufg.inf.labsimulacoes.sessoes.dominio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import br.ufg.inf.labsimulacoes.sessoes.dominio.MensagemExibida.Autoria;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * RN-28, RF-29: os contadores, os tempos e a nota gravados no encerramento, e quem entra nas métricas. Sem banco
 * nem relógio: cada momento é um instante fixo, e a sessão passa pelos mesmos métodos do domínio que os controles
 * usam.
 */
class RegistroDoEncerramentoTest {

    private static final long ID = 10;
    private static final Instant INICIO = Instant.parse("2026-11-30T13:00:00Z");
    private static final NotaDeEngajamento NOTA = new NotaDeEngajamento(4);

    // ---------------------------------------------------------------------------------------------
    // Tempos (RN-28): duração efetiva + tempo em pausa = fim − início, em segundos inteiros
    // ---------------------------------------------------------------------------------------------

    @Test
    void semPausaTudoEDuracaoEfetiva() {
        RegistroDoEncerramento registro = encerrar(emAndamento(), estadoInicial(), minutos(20));

        assertThat(registro.duracaoEfetivaSeg()).isEqualTo(20 * 60);
        assertThat(registro.tempoEmPausaSeg()).isZero();
        assertSomaExata(registro, minutos(20));
    }

    /** A pausa aberta no encerramento termina nele e entra no tempo em pausa, qualquer que seja o motivo. */
    @ParameterizedTest
    @EnumSource(value = MotivoDaPausa.class, names = {"MANUAL", "CONTEUDO_BLOQUEADO", "CENARIO_SUSPENSO"})
    void pausaAbertaNoEncerramentoEntraNoTempoEmPausa(MotivoDaPausa motivo) {
        MudancaNaSessao pausa = pausar(emAndamento(), motivo, minutos(10));

        RegistroDoEncerramento registro = encerrar(
                pausa.sessao(), estadoInicial().aplicar(pausa.evento()), minutos(15));

        assertThat(registro.duracaoEfetivaSeg()).isEqualTo(10 * 60);
        assertThat(registro.tempoEmPausaSeg()).isEqualTo(5 * 60);
        assertSomaExata(registro, minutos(15));
    }

    /** Uma pausa já retomada e outra aberta no encerramento somam. */
    @Test
    void pausaRetomadaEPausaAbertaSomam() {
        MudancaNaSessao primeira = emAndamento().pausar(MotivoDaPausa.MANUAL, minutos(5));
        MudancaNaSessao retomada = primeira.sessao().retomar(minutos(8));
        MudancaNaSessao segunda = retomada.sessao().suspenderCenario(minutos(20)).orElseThrow();
        EstadoDaSessao estado = estadoInicial()
                .aplicar(primeira.evento())
                .aplicar(retomada.evento())
                .aplicar(segunda.evento());

        RegistroDoEncerramento registro = encerrar(segunda.sessao(), estado, minutos(30));

        assertThat(registro.tempoEmPausaSeg()).isEqualTo((3 + 10) * 60);
        assertThat(registro.duracaoEfetivaSeg()).isEqualTo((30 - 13) * 60);
        assertSomaExata(registro, minutos(30));
    }

    /**
     * RN-17: a sessão passou dos 50 minutos sem ninguém conferir. Como no encerramento dos controles, a pausa do
     * limite entra antes, no momento dos 50 minutos, e a duração efetiva fica em 50 minutos.
     */
    @Test
    void pausaDosCinquentaMinutosQueNinguemConferiuFicaEmCinquentaMinutos() {
        Sessao sessao = emAndamento();
        EstadoDaSessao estado = estadoInicial();
        Instant agora = minutos(70);
        MudancaNaSessao peloTempo = sessao.pausarNoLimiteDeTempo(estado, agora).orElseThrow();
        assertThat(peloTempo.evento().em()).isEqualTo(minutos(50));

        RegistroDoEncerramento registro = encerrar(peloTempo.sessao(), estado.aplicar(peloTempo.evento()), agora);

        assertThat(registro.duracaoEfetivaSeg()).isEqualTo(50 * 60);
        assertThat(registro.tempoEmPausaSeg()).isEqualTo(20 * 60);
        assertSomaExata(registro, agora);
    }

    /**
     * Com frações de segundo, o total e a pausa são truncados uma vez cada, e a duração efetiva é a diferença:
     * truncar a duração e a pausa separadamente perderia um segundo aqui (299 + 299 = 598, e não 599).
     */
    @Test
    void fracoesDeSegundoNaoQuebramASomaExata() {
        Instant inicio = INICIO.plusMillis(700);
        Sessao sessao = Sessao.iniciar(1, 2, 3, 40, inicio).comId(ID);
        MudancaNaSessao pausa = sessao.pausar(MotivoDaPausa.MANUAL, INICIO.plusSeconds(300).plusMillis(200));
        Instant fim = INICIO.plusSeconds(600).plusMillis(100);

        RegistroDoEncerramento registro = encerrar(
                pausa.sessao(), EstadoDaSessao.inicial(sessao).aplicar(pausa.evento()), fim);

        assertThat(registro.tempoEmPausaSeg()).isEqualTo(299);
        assertThat(registro.duracaoEfetivaSeg()).isEqualTo(300);
        assertThat(registro.duracaoEfetivaSeg() + registro.tempoEmPausaSeg())
                .isEqualTo(Duration.between(inicio, fim).toSeconds())
                .isEqualTo(599);
    }

    /** O reinício limpa a tela, mas não é pausa: não muda os tempos. */
    @Test
    void reinicioNaoMudaOsTempos() {
        MudancaNaSessao reinicio = emAndamento().reiniciar(minutos(10));

        RegistroDoEncerramento registro = encerrar(
                reinicio.sessao(), estadoInicial().aplicar(reinicio.evento()), minutos(25));

        assertThat(registro.duracaoEfetivaSeg()).isEqualTo(25 * 60);
        assertThat(registro.tempoEmPausaSeg()).isZero();
    }

    /** Um relógio que voltou não deixa tempo negativo: o total fica em zero. */
    @Test
    void encerramentoAntesDoInicioFicaEmZero() {
        RegistroDoEncerramento registro = encerrar(emAndamento(), estadoInicial(), INICIO.minusSeconds(5));

        assertThat(registro.duracaoEfetivaSeg()).isZero();
        assertThat(registro.tempoEmPausaSeg()).isZero();
    }

    // ---------------------------------------------------------------------------------------------
    // Contadores e nota
    // ---------------------------------------------------------------------------------------------

    /** RN-19: as perguntas de antes do reinício continuam contando; as respostas vêm de quem chama. */
    @Test
    void perguntasDeAntesEDepoisDoReinicioSomam() {
        Sessao sessao = emAndamento();
        MudancaNaSessao reinicio = sessao.reiniciar(minutos(10));
        EstadoDaSessao estado = estadoInicial()
                .registrarMensagem(new MensagemExibida(Autoria.TURMA, "Primeira", minutos(1)))
                .registrarMensagem(new MensagemExibida(Autoria.IA, "Resposta", minutos(2)))
                .registrarMensagem(new MensagemExibida(Autoria.TURMA, "Segunda", minutos(3)))
                .aplicar(reinicio.evento())
                .registrarMensagem(new MensagemExibida(Autoria.TURMA, "Terceira", minutos(11)));
        Sessao encerrada = sessao.encerrar(minutos(12));

        RegistroDoEncerramento registro = RegistroDoEncerramento.calcular(
                encerrada, estado.encerrar(encerrada.encerradaEm()), NOTA, 7);

        assertThat(registro.perguntasDaTurma()).isEqualTo(3);
        assertThat(registro.respostasDaIa()).isEqualTo(7);
        assertThat(registro.nota()).isEqualTo(NOTA);
        assertThat(registro.comNota()).isTrue();
    }

    /** A nota é opcional: sem ela, os contadores e os tempos são gravados do mesmo jeito. */
    @Test
    void semNotaOsContadoresContinuam() {
        Sessao encerrada = emAndamento().encerrar(minutos(5));

        RegistroDoEncerramento registro = RegistroDoEncerramento.calcular(
                encerrada, estadoInicial().encerrar(encerrada.encerradaEm()), null, 2);

        assertThat(registro.nota()).isNull();
        assertThat(registro.comNota()).isFalse();
        assertThat(registro.respostasDaIa()).isEqualTo(2);
        assertThat(registro.duracaoEfetivaSeg()).isEqualTo(5 * 60);
    }

    @Test
    void contadoresNegativosSaoRecusados() {
        assertThatThrownBy(() -> new RegistroDoEncerramento(NOTA, -1, 0, 0, 0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new RegistroDoEncerramento(NOTA, 0, -1, 0, 0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new RegistroDoEncerramento(NOTA, 0, 0, -1, 0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new RegistroDoEncerramento(NOTA, 0, 0, 0, -1))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void soCalculaComASessaoEOEstadoEncerrados() {
        Sessao aberta = emAndamento();
        Sessao encerrada = aberta.encerrar(minutos(5));

        assertThatThrownBy(() -> RegistroDoEncerramento.calcular(aberta, estadoInicial().encerrar(minutos(5)), NOTA, 0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> RegistroDoEncerramento.calcular(encerrada, estadoInicial(), NOTA, 0))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void sessaoEEstadoPrecisamSerDaMesmaSessao() {
        Sessao outra = Sessao.iniciar(1, 2, 3, 40, INICIO).comId(ID + 1).encerrar(minutos(5));

        assertThatThrownBy(() -> RegistroDoEncerramento.calcular(outra, estadoInicial().encerrar(minutos(5)), NOTA, 0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("não combinam");
    }

    // ---------------------------------------------------------------------------------------------
    // Contadores refeitos do banco antes da retenção (RN-33)
    // ---------------------------------------------------------------------------------------------

    /** Os eventos e as perguntas gravados dão os mesmos contadores e tempos do encerramento. */
    @Test
    void refazDoHistoricoOsMesmosContadoresDoEncerramento() {
        MudancaNaSessao pausa = emAndamento().pausar(MotivoDaPausa.MANUAL, minutos(5));
        MudancaNaSessao retomada = pausa.sessao().retomar(minutos(8));
        MudancaNaSessao reinicio = retomada.sessao().reiniciar(minutos(10));
        Sessao encerrada = reinicio.sessao().encerrar(minutos(25));
        HistoricoDaSessao historico = new HistoricoDaSessao(
                encerrada, List.of(pausa.evento(), retomada.evento(), reinicio.evento()), 6, List.of());
        EstadoDaSessao noEncerramento = estadoInicial()
                .aplicar(pausa.evento())
                .aplicar(retomada.evento())
                .aplicar(reinicio.evento());
        for (int i = 0; i < 6; i++) {
            noEncerramento = noEncerramento.registrarMensagem(new MensagemExibida(Autoria.TURMA, "Pergunta", minutos(9)));
        }

        RegistroDoEncerramento refeito = RegistroDoEncerramento.refazer(historico, 5);

        assertThat(refeito).isEqualTo(RegistroDoEncerramento.calcular(
                encerrada, noEncerramento.encerrar(encerrada.encerradaEm()), null, 5));
        assertThat(refeito.perguntasDaTurma()).isEqualTo(6);
        assertThat(refeito.respostasDaIa()).isEqualTo(5);
        assertThat(refeito.duracaoEfetivaSeg()).isEqualTo(22 * 60);
        assertThat(refeito.tempoEmPausaSeg()).isEqualTo(3 * 60);
    }

    /** A pausa que ficou aberta até o encerramento entra no tempo em pausa, como no encerramento. */
    @Test
    void refazComAPausaAbertaNoEncerramento() {
        MudancaNaSessao pausa = emAndamento().pausar(MotivoDaPausa.MANUAL, minutos(12));
        Sessao encerrada = pausa.sessao().encerrar(minutos(30));

        RegistroDoEncerramento refeito = RegistroDoEncerramento.refazer(
                new HistoricoDaSessao(encerrada, List.of(pausa.evento()), 0, List.of()), 0);

        assertThat(refeito.duracaoEfetivaSeg()).isEqualTo(12 * 60);
        assertThat(refeito.tempoEmPausaSeg()).isEqualTo(18 * 60);
        assertSomaExata(refeito, minutos(30));
    }

    /** Só o professor dá a nota: a sessão refeita continua fora das métricas (RN-28). */
    @Test
    void contadoresRefeitosNaoTemNota() {
        Sessao encerrada = emAndamento().encerrar(minutos(5));

        RegistroDoEncerramento refeito =
                RegistroDoEncerramento.refazer(new HistoricoDaSessao(encerrada, List.of(), 2, List.of()), 2);

        assertThat(refeito.comNota()).isFalse();
        assertThat(encerrada.entraNasMetricas(refeito)).isFalse();
    }

    @Test
    void soRefazASessaoEncerrada() {
        Sessao pausada = emAndamento().pausar(MotivoDaPausa.MANUAL, minutos(5)).sessao();

        assertThatThrownBy(() -> RegistroDoEncerramento.refazer(
                        new HistoricoDaSessao(emAndamento(), List.of(), 0, List.of()), 0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Só a sessão encerrada tem os contadores refeitos, e a sessão 10 está EM_ANDAMENTO");
        assertThatThrownBy(() -> RegistroDoEncerramento.refazer(new HistoricoDaSessao(pausada, List.of(), 0, List.of()), 0))
                .isInstanceOf(IllegalArgumentException.class);
    }

    // ---------------------------------------------------------------------------------------------
    // Quem entra nas métricas (RN-28)
    // ---------------------------------------------------------------------------------------------

    @Test
    void encerradaComNotaEntraNasMetricas() {
        Sessao encerrada = emAndamento().encerrar(minutos(5));

        assertThat(encerrada.entraNasMetricas(registro(NOTA))).isTrue();
    }

    @Test
    void encerradaSemNotaNaoEntraNasMetricas() {
        Sessao encerrada = emAndamento().encerrar(minutos(5));

        assertThat(encerrada.entraNasMetricas(registro(null))).isFalse();
    }

    /** A sessão encerrada antes do registro existir não tem registro nenhum. */
    @Test
    void encerradaSemRegistroNaoEntraNasMetricas() {
        Sessao encerrada = emAndamento().encerrar(minutos(5));

        assertThat(encerrada.entraNasMetricas(null)).isFalse();
    }

    @Test
    void sessaoNaoEncerradaNaoEntraNasMetricas() {
        Sessao emAndamento = emAndamento();
        Sessao pausada = emAndamento.pausar(MotivoDaPausa.MANUAL, minutos(5)).sessao();

        assertThat(emAndamento.entraNasMetricas(registro(NOTA))).isFalse();
        assertThat(pausada.entraNasMetricas(registro(NOTA))).isFalse();
    }

    // ---------------------------------------------------------------------------------------------

    private static Sessao emAndamento() {
        return Sessao.iniciar(1, 2, 3, 40, INICIO).comId(ID);
    }

    private static EstadoDaSessao estadoInicial() {
        return EstadoDaSessao.inicial(emAndamento());
    }

    /** Encerra como os controles: a sessão e o estado no mesmo momento, e então o registro. */
    private static RegistroDoEncerramento encerrar(Sessao sessao, EstadoDaSessao estado, Instant em) {
        Sessao encerrada = sessao.encerrar(em);
        return RegistroDoEncerramento.calcular(encerrada, estado.encerrar(encerrada.encerradaEm()), NOTA, 0);
    }

    /** Pausa pelo método do domínio de cada motivo, como o caso de uso correspondente faz. */
    private static MudancaNaSessao pausar(Sessao sessao, MotivoDaPausa motivo, Instant em) {
        return switch (motivo) {
            case MANUAL -> sessao.pausar(MotivoDaPausa.MANUAL, em);
            case CONTEUDO_BLOQUEADO -> sessao.bloquearConteudo(em).orElseThrow();
            case CENARIO_SUSPENSO -> sessao.suspenderCenario(em).orElseThrow();
            case LIMITE_50_MINUTOS -> throw new IllegalArgumentException("A pausa do limite tem teste próprio");
        };
    }

    private static RegistroDoEncerramento registro(NotaDeEngajamento nota) {
        return new RegistroDoEncerramento(nota, 3, 3, 600, 60);
    }

    private static void assertSomaExata(RegistroDoEncerramento registro, Instant fim) {
        assertThat(registro.duracaoEfetivaSeg() + registro.tempoEmPausaSeg())
                .isEqualTo(Duration.between(INICIO, fim).toSeconds());
    }

    private static Instant minutos(long minutos) {
        return INICIO.plus(Duration.ofMinutes(minutos));
    }
}
