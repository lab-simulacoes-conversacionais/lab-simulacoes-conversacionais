package br.ufg.inf.labsimulacoes.sessoes.infraestrutura;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import br.ufg.inf.labsimulacoes.InfraestruturaDeTeste;
import br.ufg.inf.labsimulacoes.sessoes.DadosDeSessao;
import br.ufg.inf.labsimulacoes.sessoes.dominio.ExclusaoDasConversas;
import br.ufg.inf.labsimulacoes.sessoes.dominio.ExecucaoDaRetencao;
import br.ufg.inf.labsimulacoes.sessoes.dominio.NotaDeEngajamento;
import br.ufg.inf.labsimulacoes.sessoes.dominio.RegistroDoEncerramento;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

/**
 * A retenção das conversas no PostgreSQL real (RN-33, RNF-15). Cada teste desfaz o que gravou. O banco é dividido
 * com os outros testes, então as consultas que varrem todas as sessões são conferidas só nas sessões do teste.
 */
@SpringBootTest
@Import(InfraestruturaDeTeste.class)
@Transactional
class ExclusaoDasConversasJdbcTest {

    private static final Instant INICIO = Instant.now().truncatedTo(ChronoUnit.MICROS).minusSeconds(3600);
    private static final Instant ENCERRAMENTO = INICIO.plusSeconds(1800);
    private static final RegistroDoEncerramento CONTADORES = new RegistroDoEncerramento(null, 4, 3, 1500, 300);

    @Autowired
    private ExclusaoDasConversas exclusao;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private DataSource banco;

    private DadosDeSessao dados;
    private long professor;
    private long versao;

    @BeforeEach
    void prepararProfessorECenario() {
        dados = new DadosDeSessao(jdbc);
        professor = dados.idDe(dados.usuario("PROFESSOR"));
        versao = dados.cenarioAprovado(professor, dados.idDe(dados.usuario("CURADOR"))).versaoId();
    }

    @Test
    void listaAsAbertasEAsEncerradasComConversaOuSemContadores() {
        long semContadores = encerradaSemContadores();
        long faltandoUm = encerradaSemContadores();
        jdbc.update("UPDATE sessao SET perguntas_turma = 1, respostas_ia = 1, duracao_efetiva_seg = 60 WHERE id = ?",
                faltandoUm);
        long comContadoresEConversa = encerradaComContadores();
        conversa(comContadoresEConversa);
        long jaSemConversa = encerradaComContadores();
        long emAndamento = aberta("EM_ANDAMENTO", null);
        conversa(emAndamento);
        long pausada = aberta("PAUSADA", "MANUAL");

        assertThat(exclusao.sessoesAConferir())
                .contains(semContadores, faltandoUm, comContadoresEConversa, emAndamento, pausada)
                .doesNotContain(jaSemConversa)
                .isSorted();
    }

    @Test
    void completaOsQuatroContadoresSemMudarANota() {
        long sessao = encerradaSemContadores();
        jdbc.update("UPDATE sessao SET engajamento = 2 WHERE id = ?", sessao);

        assertThat(exclusao.completarContadores(sessao, new RegistroDoEncerramento(new NotaDeEngajamento(5), 4, 3, 1500, 300)))
                .isTrue();

        assertThat(contadores(sessao))
                .containsEntry("engajamento", 2)
                .containsEntry("perguntas_turma", 4)
                .containsEntry("respostas_ia", 3)
                .containsEntry("duracao_efetiva_seg", 1500)
                .containsEntry("tempo_pausa_seg", 300);
        assertThat(exclusao.sessoesAConferir()).doesNotContain(sessao);
    }

    /** Os quatro são regravados juntos, mesmo quando só um faltava. */
    @Test
    void completaOsQuatroJuntosQuandoSoUmFalta() {
        long sessao = encerradaSemContadores();
        jdbc.update("UPDATE sessao SET perguntas_turma = 9, respostas_ia = 9, duracao_efetiva_seg = 9 WHERE id = ?",
                sessao);

        assertThat(exclusao.completarContadores(sessao, CONTADORES)).isTrue();

        assertThat(contadores(sessao))
                .containsEntry("perguntas_turma", 4)
                .containsEntry("respostas_ia", 3)
                .containsEntry("duracao_efetiva_seg", 1500)
                .containsEntry("tempo_pausa_seg", 300);
    }

    @Test
    void naoMexeNosContadoresJaGravadosNemNaSessaoAberta() {
        long comContadores = encerradaComContadores();
        long emAndamento = aberta("EM_ANDAMENTO", null);

        assertThat(exclusao.completarContadores(comContadores, new RegistroDoEncerramento(null, 99, 99, 99, 99)))
                .isFalse();
        assertThat(exclusao.completarContadores(emAndamento, CONTADORES)).isFalse();

        assertThat(contadores(comContadores)).containsEntry("perguntas_turma", 2).containsEntry("respostas_ia", 2);
        assertThat(contadores(emAndamento)).containsEntry("perguntas_turma", null);
    }

    @Test
    void apagaSoAsMensagensDaSessaoDada() {
        long sessao = encerradaComContadores();
        long outra = encerradaComContadores();
        conversa(sessao);
        conversa(outra);

        assertThat(exclusao.apagarMensagens(sessao)).isEqualTo(2);

        assertThat(mensagens(sessao)).isZero();
        assertThat(mensagens(outra)).isEqualTo(2);
    }

    /** O banco confere de novo o que o domínio decidiu: as métricas não se perdem junto com as mensagens. */
    @Test
    void naoApagaDaSessaoAbertaNemDaSemContadores() {
        long semContadores = encerradaSemContadores();
        long emAndamento = aberta("EM_ANDAMENTO", null);
        long pausada = aberta("PAUSADA", "MANUAL");
        for (long sessao : new long[] {semContadores, emAndamento, pausada}) {
            conversa(sessao);

            assertThat(exclusao.apagarMensagens(sessao)).isZero();

            assertThat(mensagens(sessao)).isEqualTo(2);
        }
    }

    /** A sessão, os eventos e os metadados da resposta continuam (RN-33). */
    @Test
    void mantemASessaoOsEventosEOsMetadados() {
        long sessao = encerradaComContadores();
        jdbc.update("INSERT INTO evento_sessao (sessao_id, tipo, motivo, ocorrido_em) VALUES (?, 'PAUSA', 'MANUAL', ?)",
                sessao, utc(INICIO.plusSeconds(60)));
        long meta = conversa(sessao);

        exclusao.apagarMensagens(sessao);

        assertThat(mensagens(sessao)).isZero();
        assertThat(contar("SELECT count(*) FROM sessao WHERE id = ?", sessao)).isOne();
        assertThat(contar("SELECT count(*) FROM evento_sessao WHERE sessao_id = ?", sessao)).isOne();
        assertThat(contar("SELECT count(*) FROM resposta_ia_meta WHERE id = ?", meta)).isOne();
    }

    @Test
    void registraAExecucao() {
        Instant agora = Instant.now().truncatedTo(ChronoUnit.MICROS);

        exclusao.registrar(new ExecucaoDaRetencao(agora, LocalDate.of(2027, 6, 30), 2, 3, 120, 1));

        Map<String, Object> linha = jdbc.queryForMap(
                """
                SELECT fim_da_poc, sessoes_encerradas, contadores_calculados, mensagens_apagadas, sessoes_com_falha,
                       executada_em = ? AS no_momento_certo
                FROM execucao_retencao ORDER BY id DESC LIMIT 1""",
                utc(agora));
        assertThat(linha)
                .containsEntry("fim_da_poc", java.sql.Date.valueOf(LocalDate.of(2027, 6, 30)))
                .containsEntry("sessoes_encerradas", 2)
                .containsEntry("contadores_calculados", 3)
                .containsEntry("mensagens_apagadas", 120)
                .containsEntry("sessoes_com_falha", 1)
                .containsEntry("no_momento_certo", true);
    }

    /**
     * O que o trabalho gravou antes de falhar é desfeito; o que veio antes do savepoint fica. A falha chega traduzida
     * pelo {@code @Repository}, com a mesma mensagem.
     */
    @Test
    void savepointDesfazSoOQueOTrabalhoGravou() {
        long antes = encerradaSemContadores();
        long durante = encerradaSemContadores();

        assertThatThrownBy(() -> exclusao.isolado(() -> {
                    exclusao.completarContadores(durante, CONTADORES);
                    throw new IllegalStateException("falhou no meio");
                }))
                .hasMessageContaining("falhou no meio");

        assertThat(contadores(durante)).containsEntry("perguntas_turma", null);
        assertThat(contar("SELECT count(*) FROM sessao WHERE id = ?", antes)).isOne();
    }

    /** Um erro do banco no trabalho não estraga a transação: as sessões seguintes ainda são gravadas. */
    @Test
    void erroDoBancoNoSavepointNaoEstragaATransacao() {
        long sessao = encerradaSemContadores();

        assertThatThrownBy(() -> exclusao.isolado(() -> jdbc.update("UPDATE sessao SET status = 'INVALIDO' WHERE id = ?",
                        sessao)))
                .isInstanceOf(RuntimeException.class);

        assertThat(exclusao.isolado(() -> exclusao.completarContadores(sessao, CONTADORES))).isTrue();
        assertThat(contadores(sessao)).containsEntry("perguntas_turma", 4);
    }

    /** A trava fica com a transação do teste; outra conexão não a consegue até o fim dela. */
    @Test
    void travaUmaExecucaoPorVez() throws SQLException {
        assertThat(exclusao.travarExecucao()).isTrue();

        // Uma conexão nova do pool, fora da transação do teste, faz o papel da outra instância.
        try (Connection outra = banco.getConnection();
                PreparedStatement trava = outra.prepareStatement("SELECT pg_try_advisory_xact_lock(?)")) {
            trava.setLong(1, 0x5245_5445_4E43_414FL);
            try (ResultSet resultado = trava.executeQuery()) {
                assertThat(resultado.next()).isTrue();
                assertThat(resultado.getBoolean(1)).isFalse();
            }
        }
    }

    // ---------------------------------------------------------------------------------------------

    private long encerradaSemContadores() {
        return jdbc.queryForObject(
                """
                INSERT INTO sessao (professor_id, turma_id, cenario_versao_id, limite_perguntas, status, iniciada_em,
                                    encerrada_em)
                VALUES (?, ?, ?, 40, 'ENCERRADA', ?, ?) RETURNING id""",
                Long.class, professor, dados.turma(), versao, utc(INICIO), utc(ENCERRAMENTO));
    }

    private long encerradaComContadores() {
        long sessao = encerradaSemContadores();
        jdbc.update(
                """
                UPDATE sessao SET engajamento = 4, perguntas_turma = 2, respostas_ia = 2, duracao_efetiva_seg = 1740,
                                  tempo_pausa_seg = 60
                WHERE id = ?""",
                sessao);
        return sessao;
    }

    private long aberta(String status, String motivo) {
        return jdbc.queryForObject(
                """
                INSERT INTO sessao (professor_id, turma_id, cenario_versao_id, limite_perguntas, status, motivo_pausa,
                                    iniciada_em)
                VALUES (?, ?, ?, 40, ?, ?, ?) RETURNING id""",
                Long.class, professor, dados.turma(), versao, status, motivo, utc(INICIO));
    }

    /** Uma pergunta da turma e a resposta da IA, com os metadados; devolve o id dos metadados. */
    private long conversa(long sessao) {
        long meta = jdbc.queryForObject(
                """
                INSERT INTO resposta_ia_meta (provedor, modelo, versao_prompt) VALUES ('openai', 'gpt-6.1-terra',
                'personagem-v1') RETURNING id""",
                Long.class);
        dados.mensagem(sessao, "TURMA", "Quando foi o primeiro voo?", INICIO.plusSeconds(120));
        jdbc.update(
                "INSERT INTO mensagem (sessao_id, autoria, texto, resposta_ia_meta_id, criado_em) VALUES (?, 'IA', ?, ?, ?)",
                sessao, "Em 1906, em Paris.", meta, utc(INICIO.plusSeconds(130)));
        return meta;
    }

    private Map<String, Object> contadores(long sessao) {
        return jdbc.queryForMap(
                """
                SELECT engajamento, perguntas_turma, respostas_ia, duracao_efetiva_seg, tempo_pausa_seg
                FROM sessao WHERE id = ?""",
                sessao);
    }

    private long mensagens(long sessao) {
        return contar("SELECT count(*) FROM mensagem WHERE sessao_id = ?", sessao);
    }

    private long contar(String sql, long id) {
        return jdbc.queryForObject(sql, Long.class, id);
    }

    private static java.time.OffsetDateTime utc(Instant momento) {
        return momento.atOffset(ZoneOffset.UTC);
    }
}
