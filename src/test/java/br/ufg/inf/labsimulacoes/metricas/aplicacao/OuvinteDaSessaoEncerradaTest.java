package br.ufg.inf.labsimulacoes.metricas.aplicacao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import br.ufg.inf.labsimulacoes.InfraestruturaDeTeste;
import br.ufg.inf.labsimulacoes.eventos.RegistroDaSessaoAtualizado;
import br.ufg.inf.labsimulacoes.eventos.SessaoEncerrada;
import br.ufg.inf.labsimulacoes.eventos.SessaoEncerrada.Tipo;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * RF-31: o encerramento chega às métricas pelo evento, publicado como Sessões publica, dentro de uma transação. O
 * ouvinte roda depois da confirmação, em outra thread; por isso cada teste usa uma sessão própria, sem
 * {@code @Transactional}, e, quando a linha não deve mudar, espera a entrega terminar no registro de publicação
 * antes de conferir.
 */
@SpringBootTest(properties = "lab.teste.contexto=metricas")
@Import(InfraestruturaDeTeste.class)
@ExtendWith(OutputCaptureExtension.class)
class OuvinteDaSessaoEncerradaTest {

    /** As sessões não precisam existir em Sessões: Métricas guarda só o id. */
    private static final AtomicLong SESSAO = new AtomicLong(System.nanoTime() % 1_000_000_000L);

    /** Um professor fácil de achar no log, para provar que ele não aparece. */
    private static final long PROFESSOR = 987_654_321_123L;

    private static final Duration ESPERA = Duration.ofSeconds(20);
    private static final Instant INICIO = Instant.now().truncatedTo(ChronoUnit.MICROS).minus(Duration.ofHours(1));
    private static final Instant FIM = INICIO.plus(Duration.ofMinutes(30));

    @Autowired
    private ApplicationEventPublisher eventos;

    @Autowired
    private TransactionTemplate transacao;

    @Autowired
    private JdbcTemplate jdbc;

    /** (a) O evento novo grava a linha com todos os campos, sem o professor. */
    @Test
    void eventoNovoGravaALinhaComTodosOsCampos(CapturedOutput saida) {
        long id = SESSAO.incrementAndGet();

        publicar(evento(id, Tipo.SIMULACAO, 4, 12, 10, 1500, 300, FIM));

        Map<String, Object> linha = aguardarLinha(id);
        assertThat(linha)
                .containsEntry("versao_id", 20L)
                .containsEntry("turma_id", 7L)
                .containsEntry("tipo", "SIMULACAO")
                .containsEntry("engajamento", 4)
                .containsEntry("perguntas_turma", 12)
                .containsEntry("respostas_ia", 10)
                .containsEntry("duracao_efetiva_seg", 1500)
                .containsEntry("tempo_pausa_seg", 300);
        assertThat(instante(linha, "iniciada_em")).isEqualTo(INICIO);
        assertThat(instante(linha, "encerrada_em")).isEqualTo(FIM);
        assertThat(instante(linha, "atualizado_em")).as("o momento do retrato é o encerramento").isEqualTo(FIM);
        // RN-31: o professor não chega ao log de Métricas.
        assertThat(saida.getAll()).doesNotContain(String.valueOf(PROFESSOR));
    }

    /** (b) O mesmo evento entregue duas vezes deixa uma linha só, igual à da primeira entrega. */
    @Test
    void mesmoEventoDuasVezesDeixaUmaLinhaInalterada() {
        long id = SESSAO.incrementAndGet();
        SessaoEncerrada evento = evento(id, Tipo.SIMULACAO, 3, 5, 4, 900, 60, FIM);
        publicar(evento);
        Map<String, Object> primeira = aguardarLinha(id);

        publicar(evento);
        aguardarEntregas(id, 2);

        assertThat(linhas(id)).isEqualTo(1);
        assertThat(linha(id)).isEqualTo(primeira);
    }

    /** (c) Um retrato velho chegando depois de um mais novo não regride a linha. */
    @Test
    void eventoVelhoDepoisDeUmNovoNaoRegride() {
        long id = SESSAO.incrementAndGet();
        publicar(evento(id, Tipo.SIMULACAO, 4, 8, 6, 1800, 0, FIM.plusSeconds(60)));
        Map<String, Object> novo = aguardarLinha(id);

        publicar(evento(id, Tipo.SIMULACAO, 2, 5, 3, 1700, 0, FIM));
        aguardarEntregas(id, 2);

        assertThat(linha(id)).isEqualTo(novo);
    }

    /** (d) No mesmo instante, o retrato com um contador menor não diminui a linha; o maior entra. */
    @Test
    void mesmoInstanteComContadorMenorNaoDiminui() {
        long id = SESSAO.incrementAndGet();
        publicar(evento(id, Tipo.SIMULACAO, 4, 5, 4, 900, 60, FIM));
        aguardarLinha(id);

        publicar(evento(id, Tipo.SIMULACAO, 4, 5, 3, 900, 60, FIM));
        aguardarEntregas(id, 2);
        assertThat(linha(id)).containsEntry("respostas_ia", 4);

        publicar(evento(id, Tipo.SIMULACAO, 4, 5, 5, 900, 60, FIM));
        aguardarEntregas(id, 3);
        assertThat(linha(id)).containsEntry("respostas_ia", 5);
    }

    /** (e) Um retrato sem nota não apaga a nota já gravada, mesmo sendo mais novo. */
    @Test
    void engajamentoNuloNaoApagaANota() {
        long id = SESSAO.incrementAndGet();
        publicar(evento(id, Tipo.SIMULACAO, 4, 5, 4, 900, 60, FIM));
        aguardarLinha(id);

        publicar(evento(id, Tipo.SIMULACAO, null, 5, 5, 900, 60, FIM.plusSeconds(10)));
        aguardarEntregas(id, 2);

        assertThat(linha(id)).containsEntry("engajamento", 4).containsEntry("respostas_ia", 5);
    }

    /** (f) RN-28: sem a nota, a sessão é guardada do mesmo jeito, com os contadores; a consulta a deixa de fora. */
    @Test
    void semNotaGravaNuloEOsContadores() {
        long id = SESSAO.incrementAndGet();

        publicar(evento(id, Tipo.SIMULACAO, null, 9, 7, 2000, 120, FIM));

        assertThat(aguardarLinha(id))
                .containsEntry("engajamento", null)
                .containsEntry("perguntas_turma", 9)
                .containsEntry("respostas_ia", 7)
                .containsEntry("duracao_efetiva_seg", 2000)
                .containsEntry("tempo_pausa_seg", 120);
    }

    /** (g) RF-30: o tipo vem do evento. */
    @Test
    void sessaoDeControleGravaOTipo() {
        long id = SESSAO.incrementAndGet();

        publicar(evento(id, Tipo.CONTROLE, 3, 0, 0, 2700, 0, FIM));

        assertThat(aguardarLinha(id))
                .containsEntry("tipo", "CONTROLE")
                .containsEntry("perguntas_turma", 0)
                .containsEntry("respostas_ia", 0)
                .containsEntry("duracao_efetiva_seg", 2700);
    }

    // ---------------------------------------------------------------------------------------------
    // RegistroDaSessaoAtualizado: a mesma porta e o mesmo upsert
    // ---------------------------------------------------------------------------------------------

    /** A resposta tardia: o retrato atualizado depois do encerramento leva a linha de 1 para 2 respostas. */
    @Test
    void registroAtualizadoDepoisDoEncerramentoSomaNaLinha() {
        long id = SESSAO.incrementAndGet();
        publicar(evento(id, Tipo.SIMULACAO, 4, 5, 1, 900, 60, FIM));
        assertThat(aguardarLinha(id)).containsEntry("respostas_ia", 1);

        publicar(atualizacao(id, 4, 5, 2, FIM.plusSeconds(20)));
        aguardarEntregas(id, 2);

        assertThat(linha(id)).containsEntry("respostas_ia", 2).containsEntry("engajamento", 4);
        assertThat(instante(linha(id), "atualizado_em")).isEqualTo(FIM.plusSeconds(20));
    }

    /**
     * (c) A sessão antiga, recalculada pela retenção, nunca publicou o encerramento: entra na tabela por este
     * retrato, com o início e o encerramento preenchidos.
     */
    @Test
    void sessaoQueNuncaPassouPeloEncerramentoEntraPorInsert() {
        long id = SESSAO.incrementAndGet();

        publicar(atualizacao(id, null, 2, 1, FIM.plusSeconds(5)));

        Map<String, Object> linha = aguardarLinha(id);
        assertThat(linha)
                .containsEntry("engajamento", null)
                .containsEntry("perguntas_turma", 2)
                .containsEntry("respostas_ia", 1)
                .containsEntry("tipo", "SIMULACAO");
        assertThat(instante(linha, "iniciada_em")).isEqualTo(INICIO);
        assertThat(instante(linha, "encerrada_em")).isEqualTo(FIM);
        assertThat(instante(linha, "atualizado_em")).isEqualTo(FIM.plusSeconds(5));
    }

    /**
     * (d) Ordem invertida: o retrato atualizado chega antes do encerramento. A linha fica com o mais novo, e o
     * encerramento, que chega depois com menos respostas, não a regride.
     */
    @Test
    void registroAtualizadoAntesDoEncerramentoNaoRegride() {
        long id = SESSAO.incrementAndGet();
        publicar(atualizacao(id, 4, 5, 2, FIM.plusSeconds(20)));
        Map<String, Object> maisNovo = aguardarLinha(id);

        publicar(evento(id, Tipo.SIMULACAO, 4, 5, 1, 900, 60, FIM));
        aguardarEntregas(id, 2);

        assertThat(linha(id)).isEqualTo(maisNovo).containsEntry("respostas_ia", 2);
    }

    /** (e) O mesmo retrato atualizado entregue de novo não muda a linha. */
    @Test
    void reentregaDoRegistroAtualizadoNaoMudaALinha() {
        long id = SESSAO.incrementAndGet();
        RegistroDaSessaoAtualizado atualizacao = atualizacao(id, 3, 5, 3, FIM.plusSeconds(20));
        publicar(atualizacao);
        Map<String, Object> primeira = aguardarLinha(id);

        publicar(atualizacao);
        aguardarEntregas(id, 2);

        assertThat(linhas(id)).isEqualTo(1);
        assertThat(linha(id)).isEqualTo(primeira);
    }

    // ---------------------------------------------------------------------------------------------

    static RegistroDaSessaoAtualizado atualizacao(
            long id, Integer engajamento, int perguntas, int respostas, Instant atualizadoEm) {
        return new RegistroDaSessaoAtualizado(
                id, 20, 7, Tipo.SIMULACAO, engajamento, perguntas, respostas, 900, 60, INICIO, FIM, atualizadoEm);
    }

    static SessaoEncerrada evento(
            long id, Tipo tipo, Integer engajamento, int perguntas, int respostas, int duracao, int pausa,
            Instant encerradaEm) {
        return new SessaoEncerrada(
                id, 20, 7, PROFESSOR, tipo, engajamento, perguntas, respostas, duracao, pausa, INICIO, encerradaEm);
    }

    private void publicar(Object evento) {
        transacao.executeWithoutResult(status -> eventos.publishEvent(evento));
    }

    private Map<String, Object> aguardarLinha(long id) {
        await().atMost(ESPERA).until(() -> linhas(id) == 1);
        aguardarEntregas(id, 1);
        return linha(id);
    }

    /**
     * Os ouvintes de Métricas terminaram tantas entregas sobre esta sessão, somando o encerramento e as
     * atualizações do registro.
     */
    private void aguardarEntregas(long id, int entregas) {
        await().atMost(ESPERA).until(() -> jdbc.queryForObject("""
                SELECT count(*) FROM event_publication
                WHERE (listener_id LIKE '%OuvinteDaSessaoEncerrada%' OR listener_id LIKE '%OuvinteDoRegistroDaSessao%')
                  AND completion_date IS NOT NULL AND serialized_event LIKE ?""",
                Integer.class, "%\"sessaoId\":" + id + ",%")
                >= entregas);
    }

    private int linhas(long id) {
        return jdbc.queryForObject("SELECT count(*) FROM metrica_sessao WHERE sessao_id = ?", Integer.class, id);
    }

    private Map<String, Object> linha(long id) {
        return jdbc.queryForMap("""
                SELECT versao_id, turma_id, tipo, engajamento::int AS engajamento, perguntas_turma, respostas_ia,
                       duracao_efetiva_seg, tempo_pausa_seg, iniciada_em, encerrada_em, atualizado_em
                FROM metrica_sessao WHERE sessao_id = ?""", id);
    }

    private static Instant instante(Map<String, Object> linha, String coluna) {
        return ((Timestamp) linha.get(coluna)).toInstant();
    }
}
