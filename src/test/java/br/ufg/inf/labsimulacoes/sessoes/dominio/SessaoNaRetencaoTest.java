package br.ufg.inf.labsimulacoes.sessoes.dominio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import br.ufg.inf.labsimulacoes.sessoes.dominio.MensagemExibida.Autoria;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

/** O que a retenção das conversas decide sobre cada sessão depois do prazo (RN-33), sem banco. */
class SessaoNaRetencaoTest {

    private static final Instant INICIO = Instant.parse("2027-05-10T13:00:00Z");
    private static final Instant ULTIMA_MENSAGEM = INICIO.plus(Duration.ofMinutes(20));
    private static final Instant ENCERRAMENTO = INICIO.plus(Duration.ofMinutes(30));
    private static final Duration SEM_ATIVIDADE = Duration.ofHours(6);
    private static final RegistroDoEncerramento CONTADORES = new RegistroDoEncerramento(null, 1, 1, 1800, 0);

    @Test
    void ultimoRegistroDaSessaoSemNadaEhOInicio() {
        Sessao sessao = emAndamento();

        assertThat(sessao.ultimoRegistro(estado(sessao, List.of(), List.of()))).isEqualTo(INICIO);
    }

    @Test
    void ultimoRegistroEhAUltimaMensagemOuOUltimoEvento() {
        Sessao sessao = emAndamento();
        Instant reinicio = ULTIMA_MENSAGEM.plusSeconds(60);

        assertThat(sessao.ultimoRegistro(estado(sessao, List.of(), conversa()))).isEqualTo(ULTIMA_MENSAGEM);
        assertThat(sessao.ultimoRegistro(estado(sessao, List.of(EventoDaSessao.reinicio(reinicio)), conversa())))
                .isEqualTo(reinicio);
    }

    @Test
    void ultimoRegistroDaEncerradaEhOEncerramento() {
        Sessao encerrada = emAndamento().encerrar(ENCERRAMENTO);

        assertThat(encerrada.ultimoRegistro(estado(encerrada, List.of(), conversa()))).isEqualTo(ENCERRAMENTO);
    }

    @Test
    void estadoDeOutraSessaoNaoCombina() {
        Sessao sessao = emAndamento();
        EstadoDaSessao deOutra = estado(Sessao.iniciar(1, 2, 3, 40, INICIO).comId(8), List.of(), List.of());

        assertThatThrownBy(() -> sessao.ultimoRegistro(deOutra))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("A sessão 7 e o estado da sessão 8 não combinam");
    }

    @Test
    void conversaDaEncerradaComContadoresEParadaPodeSerApagada() {
        Sessao encerrada = emAndamento().encerrar(ENCERRAMENTO);
        Instant depois = ENCERRAMENTO.plus(SEM_ATIVIDADE).plusSeconds(1);

        assertThat(encerrada.conversaPodeSerApagada(CONTADORES, estado(encerrada, List.of(), conversa()), depois,
                        SEM_ATIVIDADE))
                .isTrue();
    }

    /** Sem os contadores, as métricas da sessão se perderiam com as mensagens. */
    @Test
    void conversaDaEncerradaSemContadoresFica() {
        Sessao encerrada = emAndamento().encerrar(ENCERRAMENTO);
        Instant depois = ENCERRAMENTO.plus(Duration.ofDays(1));

        assertThat(encerrada.conversaPodeSerApagada(null, estado(encerrada, List.of(), conversa()), depois,
                        SEM_ATIVIDADE))
                .isFalse();
    }

    @Test
    void conversaDaSessaoAbertaFica() {
        Sessao sessao = emAndamento();
        Instant depois = ULTIMA_MENSAGEM.plus(Duration.ofDays(1));

        assertThat(sessao.conversaPodeSerApagada(CONTADORES, estado(sessao, List.of(), conversa()), depois,
                        SEM_ATIVIDADE))
                .isFalse();
    }

    /** Uma resposta ainda pode chegar à sessão encerrada há pouco; até o fim da espera, nada é apagado. */
    @Test
    void conversaDaEncerradaHaPoucoFica() {
        Sessao encerrada = emAndamento().encerrar(ENCERRAMENTO);
        EstadoDaSessao estado = estado(encerrada, List.of(), conversa());

        assertThat(encerrada.conversaPodeSerApagada(CONTADORES, estado, ENCERRAMENTO.plusSeconds(1), SEM_ATIVIDADE))
                .isFalse();
        assertThat(encerrada.conversaPodeSerApagada(CONTADORES, estado, ENCERRAMENTO.plus(SEM_ATIVIDADE),
                        SEM_ATIVIDADE))
                .isFalse();
    }

    private static Sessao emAndamento() {
        return Sessao.iniciar(1, 2, 3, 40, INICIO).comId(7);
    }

    private static List<MensagemExibida> conversa() {
        return List.of(
                new MensagemExibida(Autoria.TURMA, "Quando foi o primeiro voo?", ULTIMA_MENSAGEM.minusSeconds(10)),
                new MensagemExibida(Autoria.IA, "Em 1906, em Paris.", ULTIMA_MENSAGEM));
    }

    private static EstadoDaSessao estado(Sessao sessao, List<EventoDaSessao> eventos, List<MensagemExibida> mensagens) {
        int perguntas = (int) mensagens.stream().filter(m -> m.autoria() == Autoria.TURMA).count();
        return EstadoDaSessao.reconstruir(new HistoricoDaSessao(sessao, eventos, perguntas, mensagens));
    }
}
