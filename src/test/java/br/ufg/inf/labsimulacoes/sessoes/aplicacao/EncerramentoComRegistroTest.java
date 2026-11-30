package br.ufg.inf.labsimulacoes.sessoes.aplicacao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import br.ufg.inf.labsimulacoes.InfraestruturaDeTeste;
import br.ufg.inf.labsimulacoes.sessoes.DadosDeSessao;
import br.ufg.inf.labsimulacoes.sessoes.DadosDeSessao.VersaoNoBanco;
import br.ufg.inf.labsimulacoes.sessoes.dominio.EstadosDasSessoes;
import br.ufg.inf.labsimulacoes.sessoes.dominio.NotaDeEngajamento;
import br.ufg.inf.labsimulacoes.sessoes.dominio.ParticipacaoDaTurma;
import br.ufg.inf.labsimulacoes.sessoes.dominio.SessaoJaEncerrada;
import br.ufg.inf.labsimulacoes.sessoes.dominio.StatusDaSessao;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * RF-29, RN-28: a nota da participação e os contadores gravados na transação do encerramento, com PostgreSQL e
 * Redis reais. A conversa completa, com o bloqueio e a resposta que chega depois do encerramento, está no
 * {@link ConversaEmSalaTest}.
 *
 * <p>Os controles usam o relógio da aplicação; para os tempos darem segundos exatos sem esperar, o início e as
 * pausas são gravados no banco a partir de um mesmo instante, e a diferença entre eles não depende de quando o
 * encerramento acontece. Sem {@code @Transactional}, porque o Redis só é gravado depois da confirmação. Usa o
 * mesmo contexto do {@link TempoDaSessaoNaAulaTest}.
 */
@SpringBootTest(properties = "lab.teste.contexto=tempo-da-sessao")
@Import(InfraestruturaDeTeste.class)
class EncerramentoComRegistroTest {

    private static final ParticipacaoDaTurma NOTA_QUATRO = ParticipacaoDaTurma.registrada(new NotaDeEngajamento(4));

    @Autowired
    private InicioDeSessao inicio;

    @Autowired
    private ControlesDaSessao controles;

    @Autowired
    private EstadosDasSessoes estados;

    @Autowired
    private StringRedisTemplate redis;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private TransactionTemplate transacao;

    private DadosDeSessao dados;
    private long turma;
    private VersaoNoBanco cenario;

    @BeforeEach
    void prepararProfessoraTurmaECenario() {
        dados = new DadosDeSessao(jdbc);
        String professora = dados.usuario("PROFESSOR");
        turma = dados.turma();
        cenario = dados.cenarioAprovado(dados.idDe(dados.usuario("PROFESSOR")), dados.idDe(dados.usuario("CURADOR")));
        SecurityContextHolder.getContext()
                .setAuthentication(new TestingAuthenticationToken(professora, null, "ROLE_PROFESSOR"));
    }

    @AfterEach
    void sair() {
        SecurityContextHolder.clearContext();
    }

    // ---------------------------------------------------------------------------------------------
    // Nota e contadores na transação confirmada
    // ---------------------------------------------------------------------------------------------

    /** Critério de aceite: os contadores e a nota ficam na sessão, junto com o encerramento. */
    @Test
    void encerramentoComNotaGravaANotaEOsContadores() {
        Instant agora = agora();
        long id = sessaoIniciadaEm(agora.minus(Duration.ofMinutes(20)));
        dados.mensagem(id, "TURMA", "Quem é você?");
        dados.mensagem(id, "IA", "Sou Santos Dumont.");
        dados.mensagem(id, "TURMA", "E o 14-bis?");

        controles.encerrar(id, NOTA_QUATRO);

        Map<String, Object> linha = linha(id);
        assertThat(linha)
                .containsEntry("status", "ENCERRADA")
                .containsEntry("engajamento", 4)
                .containsEntry("perguntas_turma", 2)
                .containsEntry("respostas_ia", 1)
                .containsEntry("tempo_pausa_seg", 0);
        assertThat((Integer) linha.get("duracao_efetiva_seg")).isGreaterThanOrEqualTo(20 * 60);
        assertSomaExata(id);
        assertThat(estados.buscar(id)).hasValueSatisfying(
                estado -> assertThat(estado.status()).isEqualTo(StatusDaSessao.ENCERRADA));
    }

    /** RN-28: sem a nota, a sessão fica fora das métricas, mas os contadores são gravados do mesmo jeito. */
    @Test
    void encerramentoSemNotaGravaOsContadoresDoMesmoJeito() {
        long id = sessaoIniciadaEm(agora().minus(Duration.ofMinutes(10)));
        dados.mensagem(id, "TURMA", "Quem é você?");
        dados.mensagem(id, "IA", "Sou Santos Dumont.");

        controles.encerrar(id, ParticipacaoDaTurma.naoRegistrada());

        assertThat(linha(id))
                .containsEntry("status", "ENCERRADA")
                .containsEntry("engajamento", null)
                .containsEntry("perguntas_turma", 1)
                .containsEntry("respostas_ia", 1);
        assertSomaExata(id);
    }

    /** Sem nenhuma pergunta, os contadores são zero, e não nulos. */
    @Test
    void sessaoSemPerguntasGravaZeros() {
        long id = inicio.iniciar(turma, cenario.cenarioId()).id();

        controles.encerrar(id, NOTA_QUATRO);

        assertThat(linha(id))
                .containsEntry("perguntas_turma", 0)
                .containsEntry("respostas_ia", 0)
                .containsEntry("tempo_pausa_seg", 0);
        assertThat(linha(id).get("duracao_efetiva_seg")).isNotNull();
    }

    // ---------------------------------------------------------------------------------------------
    // Tempos
    // ---------------------------------------------------------------------------------------------

    /**
     * A pausa aberta no encerramento termina nele e entra no tempo em pausa, qualquer que seja o motivo: a do
     * professor, a do bloqueio (RN-20) e a da suspensão do cenário (RN-25).
     */
    @ParameterizedTest
    @ValueSource(strings = {"MANUAL", "CONTEUDO_BLOQUEADO", "CENARIO_SUSPENSO"})
    void pausaAbertaNoEncerramentoEntraNoTempoEmPausa(String motivo) {
        Instant agora = agora();
        long id = sessaoIniciadaEm(agora.minus(Duration.ofMinutes(30)));
        pausadaEm(id, motivo, agora.minus(Duration.ofMinutes(10)));

        controles.encerrar(id, NOTA_QUATRO);

        Map<String, Object> linha = linha(id);
        assertThat(linha).containsEntry("duracao_efetiva_seg", 20 * 60).containsEntry("motivo_pausa", null);
        assertThat((Integer) linha.get("tempo_pausa_seg")).isGreaterThanOrEqualTo(10 * 60);
        assertSomaExata(id);
    }

    /** RN-17: passou dos 50 minutos sem ninguém conferir; a pausa do limite entra antes, e a conversa fica em 50. */
    @Test
    void maisDeCinquentaMinutosSemConferenciaFicaEmCinquenta() {
        long id = sessaoIniciadaEm(agora().minus(Duration.ofMinutes(70)));

        controles.encerrar(id, NOTA_QUATRO);

        Map<String, Object> linha = linha(id);
        assertThat(linha).containsEntry("duracao_efetiva_seg", 50 * 60);
        assertThat((Integer) linha.get("tempo_pausa_seg")).isGreaterThanOrEqualTo(20 * 60);
        assertSomaExata(id);
        assertThat(jdbc.queryForList("SELECT motivo FROM evento_sessao WHERE sessao_id = ?", String.class, id))
                .containsExactly("LIMITE_50_MINUTOS");
    }

    // ---------------------------------------------------------------------------------------------
    // Atomicidade e repetição
    // ---------------------------------------------------------------------------------------------

    /**
     * Critério de aceite: os contadores estão na mesma transação do encerramento. Desfeita a transação, nada
     * fica: nem o status, nem a nota, nem os contadores, e o Redis continua com o estado de antes.
     */
    @Test
    void encerramentoDesfeitoNaoGravaNada() {
        long id = inicio.iniciar(turma, cenario.cenarioId()).id();
        dados.mensagem(id, "TURMA", "Quem é você?");
        String chave = "sessao:" + id + ":estado";
        String noRedisAntes = redis.opsForValue().get(chave);
        assertThat(noRedisAntes).isNotNull();

        transacao.executeWithoutResult(status -> {
            assertThat(controles.encerrar(id, NOTA_QUATRO).status()).isEqualTo(StatusDaSessao.ENCERRADA);
            status.setRollbackOnly();
        });

        assertThat(linha(id))
                .containsEntry("status", "EM_ANDAMENTO")
                .containsEntry("encerrada_em", null)
                .containsEntry("engajamento", null)
                .containsEntry("perguntas_turma", null)
                .containsEntry("respostas_ia", null)
                .containsEntry("duracao_efetiva_seg", null)
                .containsEntry("tempo_pausa_seg", null);
        assertThat(redis.opsForValue().get(chave)).isEqualTo(noRedisAntes);
    }

    /** RN-19: encerrar de novo é recusado, e a nota e os contadores do primeiro encerramento ficam como estão. */
    @Test
    void encerrarDuasVezesNaoRegravaNadaDoPrimeiro() {
        long id = inicio.iniciar(turma, cenario.cenarioId()).id();
        dados.mensagem(id, "TURMA", "Quem é você?");
        controles.encerrar(id, NOTA_QUATRO);
        Map<String, Object> primeiro = linha(id);
        dados.mensagem(id, "TURMA", "Gravada por fora, depois do encerramento");

        assertThatThrownBy(() -> controles.encerrar(id, ParticipacaoDaTurma.registrada(new NotaDeEngajamento(1))))
                .isInstanceOf(SessaoJaEncerrada.class);
        assertThatThrownBy(() -> controles.encerrar(id, ParticipacaoDaTurma.naoRegistrada()))
                .isInstanceOf(SessaoJaEncerrada.class);

        assertThat(linha(id)).isEqualTo(primeiro).containsEntry("engajamento", 4).containsEntry("perguntas_turma", 1);
    }

    @Test
    void participacaoEObrigatoriaNaChamada() {
        long id = inicio.iniciar(turma, cenario.cenarioId()).id();

        assertThatThrownBy(() -> controles.encerrar(id, null)).isInstanceOf(NullPointerException.class);
        assertThat(linha(id)).containsEntry("status", "EM_ANDAMENTO");
    }

    // ---------------------------------------------------------------------------------------------

    private static Instant agora() {
        return Instant.now().truncatedTo(ChronoUnit.MICROS);
    }

    /** Inicia pelo caso de uso e grava o início no banco, apagando a chave do Redis, que tem o início antigo. */
    private long sessaoIniciadaEm(Instant iniciada) {
        long id = inicio.iniciar(turma, cenario.cenarioId()).id();
        jdbc.update("UPDATE sessao SET iniciada_em = ? WHERE id = ?", iniciada.atOffset(ZoneOffset.UTC), id);
        redis.delete("sessao:" + id + ":estado");
        return id;
    }

    /** A sessão pausada no momento dado com o motivo dado, como cada caso de uso de pausa grava. */
    private void pausadaEm(long id, String motivo, Instant em) {
        jdbc.update("INSERT INTO evento_sessao (sessao_id, tipo, motivo, ocorrido_em) VALUES (?, 'PAUSA', ?, ?)",
                id, motivo, em.atOffset(ZoneOffset.UTC));
        jdbc.update("UPDATE sessao SET status = 'PAUSADA', motivo_pausa = ? WHERE id = ?", motivo, id);
    }

    private Map<String, Object> linha(long id) {
        return jdbc.queryForMap("""
                SELECT status, motivo_pausa, encerrada_em, engajamento::int AS engajamento, perguntas_turma, respostas_ia,
                       duracao_efetiva_seg, tempo_pausa_seg
                FROM sessao WHERE id = ?""", id);
    }

    /** Duração efetiva + tempo em pausa = encerramento − início, em segundos inteiros, como está no banco. */
    private void assertSomaExata(long id) {
        Map<String, Object> soma = jdbc.queryForMap("""
                SELECT duracao_efetiva_seg + tempo_pausa_seg AS soma,
                       floor(extract(epoch FROM encerrada_em - iniciada_em))::int AS total
                FROM sessao WHERE id = ?""", id);
        assertThat(soma.get("soma")).isEqualTo(soma.get("total"));
    }
}
