package br.ufg.inf.labsimulacoes.sessoes.aplicacao;

import static org.assertj.core.api.Assertions.assertThat;

import br.ufg.inf.labsimulacoes.InfraestruturaDeTeste;
import br.ufg.inf.labsimulacoes.sessoes.DadosDeSessao;
import br.ufg.inf.labsimulacoes.sessoes.dominio.ExecucaoDaRetencao;
import br.ufg.inf.labsimulacoes.sessoes.dominio.PrazoDeRetencao;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

/**
 * Critérios de aceite da retenção (RN-33, RNF-15), no PostgreSQL real: depois do prazo, as sessões abertas esquecidas
 * são encerradas, as conversas das sessões encerradas são apagadas, e as métricas, as sinalizações e as versões dos
 * cenários continuam intactas; cada execução fica registrada. Textos inventados; o teste desfaz o que gravou.
 *
 * <p>O banco é dividido com os outros testes, então as quantidades da execução são conferidas como mínimos, e o
 * resto só nas sessões do teste.
 */
@SpringBootTest
@Import(InfraestruturaDeTeste.class)
@Transactional
class RetencaoAposOPrazoTest {

    private static final ZoneId ESCOLA = ZoneId.of("America/Sao_Paulo");
    private static final Instant AGORA = Instant.now().truncatedTo(ChronoUnit.MICROS);
    /** Já passaram mais de 90 dias do fim da POC. */
    private static final PrazoDeRetencao VENCIDO = new PrazoDeRetencao(LocalDate.now(ESCOLA).minusDays(91), ESCOLA);
    /** O fim da POC foi hoje: as conversas ainda ficam guardadas. */
    private static final PrazoDeRetencao EM_CURSO = new PrazoDeRetencao(LocalDate.now(ESCOLA), ESCOLA);
    private static final Instant INICIO = AGORA.minus(Duration.ofDays(120));
    private static final String PERGUNTA = "Quando foi o primeiro voo?";
    private static final String RESPOSTA = "Voei em 1901, em Paris.";

    @Autowired
    private RetencaoDasConversas retencao;

    @Autowired
    private JdbcTemplate jdbc;

    private DadosDeSessao dados;
    private long professora;
    private long versao;
    /** Encerrada com a nota e os contadores do RF-29, com uma resposta sinalizada. */
    private long comRegistro;
    /** Encerrada antes do RF-29: sem nota nem contadores. */
    private long semContadores;
    /** Pausada há 120 dias e nunca encerrada: esquecida. */
    private long esquecida;
    private long meta;
    private long sinalizacao;

    @BeforeEach
    void prepararSessoes() {
        dados = new DadosDeSessao(jdbc);
        professora = dados.idDe(dados.usuario("PROFESSOR"));
        versao = dados.cenarioAprovado(professora, dados.idDe(dados.usuario("CURADOR"))).versaoId();

        comRegistro = encerrada(INICIO, INICIO.plus(Duration.ofMinutes(40)));
        jdbc.update(
                """
                UPDATE sessao SET engajamento = 4, perguntas_turma = 1, respostas_ia = 1, duracao_efetiva_seg = 2280,
                                  tempo_pausa_seg = 120
                WHERE id = ?""",
                comRegistro);
        meta = jdbc.queryForObject(
                """
                INSERT INTO resposta_ia_meta (provedor, modelo, versao_prompt, tokens_entrada, tokens_saida, custo)
                VALUES ('openai', 'gpt-6.1-terra', 'personagem-v1', 316, 40, 0.002) RETURNING id""",
                Long.class);
        dados.mensagem(comRegistro, "TURMA", PERGUNTA, INICIO.plusSeconds(180));
        long resposta = jdbc.queryForObject(
                """
                INSERT INTO mensagem (sessao_id, autoria, texto, resposta_ia_meta_id, criado_em)
                VALUES (?, 'IA', ?, ?, ?) RETURNING id""",
                Long.class, comRegistro, RESPOSTA, meta, utc(INICIO.plusSeconds(190)));
        sinalizacao = sinalizar(comRegistro, resposta);

        // 30 minutos, com 5 em pausa; duas perguntas e uma resposta, uma delas antes de um reinício.
        Instant inicioAntigo = INICIO.plus(Duration.ofDays(1));
        semContadores = encerrada(inicioAntigo, inicioAntigo.plus(Duration.ofMinutes(30)));
        evento(semContadores, "PAUSA", "MANUAL", inicioAntigo.plus(Duration.ofMinutes(10)));
        evento(semContadores, "RETOMADA", null, inicioAntigo.plus(Duration.ofMinutes(15)));
        evento(semContadores, "REINICIO", null, inicioAntigo.plus(Duration.ofMinutes(16)));
        dados.mensagem(semContadores, "TURMA", "Quem inventou o avião?", inicioAntigo.plus(Duration.ofMinutes(2)));
        long outraMeta = jdbc.queryForObject(
                "INSERT INTO resposta_ia_meta (provedor, modelo, versao_prompt) VALUES ('openai', 'gpt-6.1-terra', 'personagem-v1') RETURNING id",
                Long.class);
        jdbc.update(
                "INSERT INTO mensagem (sessao_id, autoria, texto, resposta_ia_meta_id, criado_em) VALUES (?, 'IA', ?, ?, ?)",
                semContadores, "Eu, com o 14-bis.", outraMeta, utc(inicioAntigo.plus(Duration.ofMinutes(3))));
        dados.mensagem(semContadores, "TURMA", "E depois?", inicioAntigo.plus(Duration.ofMinutes(20)));

        esquecida = aberta("PAUSADA", "MANUAL", INICIO);
        dados.mensagem(esquecida, "TURMA", "Você tinha medo de voar?", INICIO.plusSeconds(60));
        evento(esquecida, "PAUSA", "MANUAL", INICIO.plusSeconds(120));
    }

    @Test
    void depoisDoPrazoApagaAsConversas() {
        retencao.executar(AGORA, VENCIDO).orElseThrow();

        assertThat(mensagens(comRegistro)).isZero();
        assertThat(mensagens(semContadores)).isZero();
        assertThat(mensagens(esquecida)).isZero();
    }

    /**
     * A sessão que o professor nunca encerrou é encerrada no último registro, sem a nota, com os contadores, e tem a
     * conversa apagada: as conversas dela não ficam guardadas para sempre.
     */
    @Test
    void sessaoEsquecidaEhEncerradaEApagada() {
        ExecucaoDaRetencao execucao = retencao.executar(AGORA, VENCIDO).orElseThrow();

        assertThat(jdbc.queryForMap(
                        "SELECT status, motivo_pausa, encerrada_em = ? AS no_ultimo_registro FROM sessao WHERE id = ?",
                        utc(INICIO.plusSeconds(120)), esquecida))
                .containsEntry("status", "ENCERRADA")
                .containsEntry("motivo_pausa", null)
                .containsEntry("no_ultimo_registro", true);
        assertThat(registro(esquecida))
                .containsEntry("engajamento", null)
                .containsEntry("perguntas_turma", 1)
                .containsEntry("respostas_ia", 0)
                .containsEntry("duracao_efetiva_seg", 120)
                .containsEntry("tempo_pausa_seg", 0);
        assertThat(contar("SELECT count(*) FROM evento_sessao WHERE sessao_id = ?", esquecida)).isOne();
        assertThat(execucao.sessoesEncerradas()).isGreaterThanOrEqualTo(1);
    }

    /** A sessão aberta usada há pouco pode estar numa aula: fica aberta, com a conversa. */
    @Test
    void sessaoAbertaUsadaHaPoucoFicaAberta() {
        long recente = aberta("EM_ANDAMENTO", null, AGORA.minus(Duration.ofMinutes(30)));
        dados.mensagem(recente, "TURMA", "Como era Paris?", AGORA.minus(Duration.ofMinutes(5)));

        retencao.executar(AGORA, VENCIDO).orElseThrow();

        assertThat(jdbc.queryForObject("SELECT status FROM sessao WHERE id = ?", String.class, recente))
                .isEqualTo("EM_ANDAMENTO");
        assertThat(mensagens(recente)).isOne();
    }

    /** A sessão com o registro do RF-29 fica como estava: a nota e os contadores são as métricas dela. */
    @Test
    void metricasDaSessaoContinuamIntactas() {
        retencao.executar(AGORA, VENCIDO).orElseThrow();

        assertThat(registro(comRegistro))
                .containsEntry("engajamento", 4)
                .containsEntry("perguntas_turma", 1)
                .containsEntry("respostas_ia", 1)
                .containsEntry("duracao_efetiva_seg", 2280)
                .containsEntry("tempo_pausa_seg", 120);
        assertThat(jdbc.queryForMap("SELECT tokens_entrada, tokens_saida, custo FROM resposta_ia_meta WHERE id = ?", meta))
                .containsEntry("tokens_entrada", 316)
                .containsEntry("tokens_saida", 40)
                .containsEntry("custo", new java.math.BigDecimal("0.002000"));
        assertThat(contar("SELECT count(*) FROM evento_sessao WHERE sessao_id = ?", semContadores)).isEqualTo(3);
    }

    /** Os contadores que faltavam vêm das mensagens e dos eventos, antes de as mensagens serem apagadas. */
    @Test
    void calculaOsContadoresQueFaltavamAntesDeApagar() {
        ExecucaoDaRetencao execucao = retencao.executar(AGORA, VENCIDO).orElseThrow();

        assertThat(registro(semContadores))
                .containsEntry("engajamento", null)
                .containsEntry("perguntas_turma", 2)
                .containsEntry("respostas_ia", 1)
                .containsEntry("duracao_efetiva_seg", 25 * 60)
                .containsEntry("tempo_pausa_seg", 5 * 60);
        assertThat(execucao.contadoresCalculados()).isGreaterThanOrEqualTo(1);
    }

    /** A sinalização perde só a referência à mensagem; o que a triagem usa fica nela (RN-33). */
    @Test
    void sinalizacoesContinuamIntactas() {
        retencao.executar(AGORA, VENCIDO).orElseThrow();

        assertThat(jdbc.queryForMap(
                        """
                        SELECT sessao_id, mensagem_id, resposta_ia_meta_id, cenario_versao_id, pergunta, resposta, status
                        FROM sinalizacao WHERE id = ?""",
                        sinalizacao))
                .containsEntry("sessao_id", comRegistro)
                .containsEntry("mensagem_id", null)
                .containsEntry("resposta_ia_meta_id", meta)
                .containsEntry("cenario_versao_id", versao)
                .containsEntry("pergunta", PERGUNTA)
                .containsEntry("resposta", RESPOSTA)
                .containsEntry("status", "PENDENTE");
    }

    @Test
    void versoesDosCenariosContinuamIntactas() {
        Map<String, Object> antes = versao();

        retencao.executar(AGORA, VENCIDO).orElseThrow();

        assertThat(versao()).isEqualTo(antes);
        assertThat(jdbc.queryForObject("SELECT cenario_versao_id FROM sessao WHERE id = ?", Long.class, comRegistro))
                .isEqualTo(versao);
    }

    @Test
    void cadaExecucaoFicaRegistrada() {
        ExecucaoDaRetencao primeira = retencao.executar(AGORA, VENCIDO).orElseThrow();
        ExecucaoDaRetencao segunda = retencao.executar(AGORA.plusSeconds(60), VENCIDO).orElseThrow();

        assertThat(primeira.mensagensApagadas()).isGreaterThanOrEqualTo(5);
        assertThat(segunda).isEqualTo(new ExecucaoDaRetencao(AGORA.plusSeconds(60), VENCIDO.fimDaPoc(), 0, 0, 0, 0));
        assertThat(jdbc.queryForList(
                        """
                        SELECT fim_da_poc, sessoes_encerradas, contadores_calculados, mensagens_apagadas,
                               sessoes_com_falha
                        FROM execucao_retencao
                        WHERE executada_em IN (?, ?) ORDER BY executada_em""",
                        utc(AGORA), utc(AGORA.plusSeconds(60))))
                .containsExactly(
                        Map.of("fim_da_poc", java.sql.Date.valueOf(VENCIDO.fimDaPoc()),
                                "sessoes_encerradas", primeira.sessoesEncerradas(),
                                "contadores_calculados", primeira.contadoresCalculados(),
                                "mensagens_apagadas", primeira.mensagensApagadas(),
                                "sessoes_com_falha", 0),
                        Map.of("fim_da_poc", java.sql.Date.valueOf(VENCIDO.fimDaPoc()),
                                "sessoes_encerradas", 0,
                                "contadores_calculados", 0,
                                "mensagens_apagadas", 0,
                                "sessoes_com_falha", 0));
    }

    /**
     * Uma sessão com dados que a conta dos contadores não aceita, como mais de 68 anos de duração, fica como estava,
     * com as mensagens, e a falha entra no registro; as conversas das outras são apagadas do mesmo jeito.
     */
    @Test
    void falhaNumaSessaoNaoImpedeAsOutras() {
        long comDadoRuim = encerrada(Instant.parse("1950-01-01T12:00:00Z"), INICIO);
        dados.mensagem(comDadoRuim, "TURMA", "Quem inventou o avião?", INICIO.minusSeconds(60));

        ExecucaoDaRetencao execucao = retencao.executar(AGORA, VENCIDO).orElseThrow();

        assertThat(execucao.sessoesComFalha()).isGreaterThanOrEqualTo(1);
        assertThat(mensagens(comDadoRuim)).isOne();
        assertThat(registro(comDadoRuim)).containsEntry("perguntas_turma", null);
        assertThat(mensagens(comRegistro)).isZero();
        assertThat(mensagens(semContadores)).isZero();
        assertThat(jdbc.queryForObject(
                        "SELECT sessoes_com_falha FROM execucao_retencao WHERE executada_em = ?", Integer.class,
                        utc(AGORA)))
                .isEqualTo(execucao.sessoesComFalha());
    }

    /**
     * O que a retenção já tinha gravado numa sessão que falhou no meio é desfeito: aqui, a pausa dos 50 minutos da
     * esquecida desde 1950, cuja duração a conta do encerramento não aceita.
     */
    @Test
    void falhaNoMeioDaSessaoDesfazOQueElaJaTinhaGravado() {
        long desde1950 = aberta("EM_ANDAMENTO", null, Instant.parse("1950-01-01T12:00:00Z"));
        dados.mensagem(desde1950, "TURMA", "Quem inventou o avião?", INICIO);

        ExecucaoDaRetencao execucao = retencao.executar(AGORA, VENCIDO).orElseThrow();

        assertThat(execucao.sessoesComFalha()).isGreaterThanOrEqualTo(1);
        assertThat(jdbc.queryForMap("SELECT status, motivo_pausa FROM sessao WHERE id = ?", desde1950))
                .containsEntry("status", "EM_ANDAMENTO")
                .containsEntry("motivo_pausa", null);
        assertThat(contar("SELECT count(*) FROM evento_sessao WHERE sessao_id = ?", desde1950)).isZero();
        assertThat(mensagens(desde1950)).isOne();
        assertThat(mensagens(esquecida)).isZero();
    }

    /**
     * Uma resposta da IA ainda pode chegar à sessão encerrada há pouco; a conversa dela fica até a sessão estar sem
     * registro há mais de {@code sessoes.retencao.sem-atividade}, e os contadores continuam valendo.
     */
    @Test
    void encerradaHaPoucoFicaComAConversa() {
        long recente = encerrada(AGORA.minus(Duration.ofMinutes(30)), AGORA.minus(Duration.ofMinutes(5)));
        jdbc.update(
                """
                UPDATE sessao SET perguntas_turma = 1, respostas_ia = 0, duracao_efetiva_seg = 1500, tempo_pausa_seg = 0
                WHERE id = ?""",
                recente);
        dados.mensagem(recente, "TURMA", "Você voou de novo?", AGORA.minus(Duration.ofMinutes(6)));

        retencao.executar(AGORA, VENCIDO).orElseThrow();
        assertThat(mensagens(recente)).isOne();

        retencao.executar(AGORA.plus(Duration.ofHours(7)), VENCIDO).orElseThrow();
        assertThat(mensagens(recente)).isZero();
    }

    /** Antes do prazo, nada é apagado nem registrado. */
    @Test
    void antesDoPrazoNadaMuda() {
        long execucoes = jdbc.queryForObject("SELECT count(*) FROM execucao_retencao", Long.class);

        assertThat(retencao.executar(AGORA, EM_CURSO)).isEqualTo(Optional.empty());

        assertThat(mensagens(comRegistro)).isEqualTo(2);
        assertThat(mensagens(semContadores)).isEqualTo(3);
        assertThat(registro(semContadores)).containsEntry("perguntas_turma", null);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM execucao_retencao", Long.class)).isEqualTo(execucoes);
    }

    // ---------------------------------------------------------------------------------------------

    private long encerrada(Instant inicio, Instant fim) {
        return jdbc.queryForObject(
                """
                INSERT INTO sessao (professor_id, turma_id, cenario_versao_id, limite_perguntas, status, iniciada_em,
                                    encerrada_em)
                VALUES (?, ?, ?, 40, 'ENCERRADA', ?, ?) RETURNING id""",
                Long.class, professora, dados.turma(), versao, utc(inicio), utc(fim));
    }

    private long aberta(String status, String motivo, Instant inicio) {
        return jdbc.queryForObject(
                """
                INSERT INTO sessao (professor_id, turma_id, cenario_versao_id, limite_perguntas, status, motivo_pausa,
                                    iniciada_em)
                VALUES (?, ?, ?, 40, ?, ?, ?) RETURNING id""",
                Long.class, professora, dados.turma(), versao, status, motivo, utc(inicio));
    }

    private void evento(long sessao, String tipo, String motivo, Instant em) {
        jdbc.update("INSERT INTO evento_sessao (sessao_id, tipo, motivo, ocorrido_em) VALUES (?, ?, ?, ?)",
                sessao, tipo, motivo, utc(em));
    }

    /** Como a Auditoria grava: com a cópia da pergunta, da resposta e dos metadados. */
    private long sinalizar(long sessao, long resposta) {
        return jdbc.queryForObject(
                """
                INSERT INTO sinalizacao (sessao_id, sessao_iniciada_em, sessao_professor_id, cenario_versao_id,
                                         mensagem_id, resposta_ia_meta_id, metadados_da_resposta, pergunta, resposta,
                                         respondida_em, tipo, gravidade_percebida, justificativa, sinalizado_por_id,
                                         perfil, criada_em)
                VALUES (?, ?, ?, ?, ?, ?, '{"provedor": "openai"}'::jsonb, ?, ?, ?, 'ERRO_HISTORICO', 'GRAVE',
                        'O voo homologado foi em 1906.', ?, 'PROFESSOR', ?) RETURNING id""",
                Long.class, sessao, utc(INICIO), professora, versao, resposta, meta, PERGUNTA, RESPOSTA,
                utc(INICIO.plusSeconds(190)), professora, utc(INICIO.plusSeconds(600)));
    }

    private Map<String, Object> registro(long sessao) {
        return jdbc.queryForMap(
                """
                SELECT engajamento, perguntas_turma, respostas_ia, duracao_efetiva_seg, tempo_pausa_seg
                FROM sessao WHERE id = ?""",
                sessao);
    }

    private Map<String, Object> versao() {
        return jdbc.queryForMap(
                "SELECT status, titulo, conteudo::text AS conteudo, aprovado_em FROM cenario_versao WHERE id = ?", versao);
    }

    private long mensagens(long sessao) {
        return contar("SELECT count(*) FROM mensagem WHERE sessao_id = ?", sessao);
    }

    private long contar(String sql, long id) {
        return jdbc.queryForObject(sql, Long.class, id);
    }

    private static OffsetDateTime utc(Instant momento) {
        return momento.atOffset(ZoneOffset.UTC);
    }
}
