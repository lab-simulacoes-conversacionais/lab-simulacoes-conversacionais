package br.ufg.inf.labsimulacoes.sessoes.aplicacao;

import br.ufg.inf.labsimulacoes.eventos.SessaoEncerrada;
import br.ufg.inf.labsimulacoes.sessoes.MetricasDasSessoes;
import io.micrometer.core.instrument.Clock;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * RNF-03, issue #120: o tempo do envio da pergunta até a primeira frase aprovada sair pelo canal da resposta, no
 * Timer {@value #METRICA}, com histograma nos limites de {@link #LIMITES}, inclusive o de 3 s do RNF-03. No
 * Prometheus, vira {@code simulacao_primeira_frase_seconds}, e a fração dentro de 3 s é o bucket {@code le="3.0"}
 * sobre a contagem.
 *
 * <p>A medição começa quando a requisição da pergunta chega ao controller e só vale se a pergunta for aceita; termina
 * quando o primeiro evento {@code trecho} daquela pergunta é enviado. Cobre a moderação da pergunta, a gravação, a
 * abertura do canal, a geração até a primeira frase e a moderação dela. Não cobre a rede até o navegador nem o
 * desenho da frase na tela.
 *
 * <p>Só a primeira resposta de cada pergunta conta. Toda saída sem a primeira frase descarta a medição: bloqueio,
 * falha, dado pessoal, tela fechada, nova pergunta na mesma sessão e encerramento. Assim, o "tentar de novo" e a
 * reconexão não geram uma medição de minutos.
 *
 * <p>As medições em curso ficam num mapa em memória, por sessão, porque a aplicação roda numa instância só (Stack,
 * seção 4), como a vez de responder em {@link ConversaDaSessao}. O mapa não cresce sem limite: a medição mais velha
 * que {@link #VALIDADE} é descartada a cada pergunta nova, e acima de {@link #LIMITE_DE_SESSOES} sessões a pergunta
 * nova não é medida. O Timer não tem tags: nenhum id de sessão, professor ou turma (RNF-01).
 */
@Component
public class PrimeiraFraseNaTela {

    public static final String METRICA = MetricasDasSessoes.PRIMEIRA_FRASE;

    /** Os limites do histograma, de 0,5 s a 10 s, com o de 3 s do RNF-03. */
    static final Duration[] LIMITES = {
        Duration.ofMillis(500),
        Duration.ofSeconds(1),
        Duration.ofMillis(1500),
        Duration.ofSeconds(2),
        Duration.ofMillis(2500),
        Duration.ofSeconds(3),
        Duration.ofSeconds(4),
        Duration.ofSeconds(5),
        Duration.ofMillis(7500),
        Duration.ofSeconds(10)
    };

    /** Bem acima do prazo do canal da resposta (60 + 60 s): uma pergunta sem canal não fica para sempre. */
    static final Duration VALIDADE = Duration.ofMinutes(5);

    /** Muito acima das sessões em andamento ao mesmo tempo numa escola. */
    static final int LIMITE_DE_SESSOES = 1_000;

    /** Uma medição em curso: a amostra do Timer e o momento do início, no relógio do registro de métricas. */
    public record Inicio(Timer.Sample amostra, long inicioEmNanos) {

        public Inicio {
            Objects.requireNonNull(amostra, "amostra");
        }
    }

    private final Clock relogio;
    private final MeterRegistry metricas;
    private final Timer timer;
    private final ConcurrentMap<Long, Inicio> emCurso = new ConcurrentHashMap<>();

    PrimeiraFraseNaTela(MeterRegistry metricas) {
        this.metricas = metricas;
        this.relogio = metricas.config().clock();
        this.timer = Timer.builder(METRICA)
                .description("Do envio da pergunta até a primeira frase aprovada sair pelo canal da resposta (RNF-03)")
                .serviceLevelObjectives(LIMITES)
                .register(metricas);
    }

    /** Começa a medir, antes de a pergunta ser conferida; só vale se ela for aceita ({@link #perguntaAceita}). */
    public Inicio comecar() {
        return new Inicio(Timer.start(metricas), relogio.monotonicTime());
    }

    /**
     * A pergunta foi aceita: a medição passa a esperar a primeira frase. Uma medição anterior da mesma sessão, de uma
     * pergunta que não teve a primeira frase, é descartada.
     */
    public void perguntaAceita(long sessaoId, Inicio inicio) {
        Objects.requireNonNull(inicio, "inicio");
        long agora = relogio.monotonicTime();
        emCurso.values().removeIf(outro -> agora - outro.inicioEmNanos() > VALIDADE.toNanos());
        emCurso.remove(sessaoId);
        if (emCurso.size() < LIMITE_DE_SESSOES) {
            emCurso.put(sessaoId, inicio);
        }
    }

    /** Uma frase saiu pelo canal; se é a primeira da pergunta em curso, a medição termina. */
    public void fraseEnviada(long sessaoId) {
        Inicio inicio = emCurso.remove(sessaoId);
        if (inicio != null) {
            inicio.amostra().stop(timer);
        }
    }

    /** A pergunta saiu sem a primeira frase (bloqueio, falha, dado pessoal, tela fechada): nada é medido. */
    public void descartar(long sessaoId) {
        emCurso.remove(sessaoId);
    }

    /** O encerramento também descarta a medição em curso da sessão. */
    @EventListener
    void aoEncerrar(SessaoEncerrada evento) {
        descartar(evento.sessaoId());
    }

    /** Quantas medições estão em curso; para os testes. */
    int emCurso() {
        return emCurso.size();
    }

    boolean medindo(long sessaoId) {
        return emCurso.containsKey(sessaoId);
    }
}
