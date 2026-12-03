package br.ufg.inf.labsimulacoes.metricas.aplicacao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import br.ufg.inf.labsimulacoes.InfraestruturaDeTeste;
import br.ufg.inf.labsimulacoes.LimpezaSemGatilhos;
import br.ufg.inf.labsimulacoes.auditoria.aplicacao.RegistroDeSinalizacao;
import br.ufg.inf.labsimulacoes.auditoria.aplicacao.TriagemDeSinalizacoes;
import br.ufg.inf.labsimulacoes.auditoria.dominio.GravidadeFinal;
import br.ufg.inf.labsimulacoes.auditoria.dominio.GravidadePercebida;
import br.ufg.inf.labsimulacoes.auditoria.dominio.TipoDeErro;
import br.ufg.inf.labsimulacoes.metricas.dominio.DesempenhoNoQuiz;
import br.ufg.inf.labsimulacoes.metricas.dominio.Engajamento;
import br.ufg.inf.labsimulacoes.metricas.dominio.FiltroDasMetricas;
import br.ufg.inf.labsimulacoes.metricas.dominio.ForaDasMetricas;
import br.ufg.inf.labsimulacoes.metricas.dominio.Indicadores;
import br.ufg.inf.labsimulacoes.metricas.dominio.TaxaDeErros;
import br.ufg.inf.labsimulacoes.sessoes.DadosDeSessao;
import br.ufg.inf.labsimulacoes.sessoes.DadosDeSessao.VersaoNoBanco;
import br.ufg.inf.labsimulacoes.sessoes.aplicacao.AplicacaoDoQuiz;
import br.ufg.inf.labsimulacoes.sessoes.aplicacao.ControlesDaSessao;
import br.ufg.inf.labsimulacoes.sessoes.aplicacao.InicioDeSessao;
import br.ufg.inf.labsimulacoes.sessoes.dominio.ExclusaoDasConversas;
import br.ufg.inf.labsimulacoes.sessoes.dominio.NotaDeEngajamento;
import br.ufg.inf.labsimulacoes.sessoes.dominio.ParticipacaoDaTurma;
import br.ufg.inf.labsimulacoes.sessoes.dominio.RespostasDaQuestao;
import br.ufg.inf.labsimulacoes.sessoes.dominio.ResultadoDoQuiz;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * RF-31, de ponta a ponta: uma aula pelos casos de uso de verdade (sessão, resposta da IA, sinalização confirmada,
 * quiz e encerramento com nota) chega às métricas pelos eventos, e a consulta devolve os números esperados.
 *
 * <p>Critério de aceite da RN-29: a taxa de erros continua correta depois da exclusão das conversas. As mensagens são
 * apagadas pelo mesmo caminho do job de retenção ({@link ExclusaoDasConversas#apagarMensagens}), e a consulta, feita
 * de novo, devolve os mesmos indicadores.
 *
 * <p>Sem {@code @Transactional}, porque os ouvintes só recebem os eventos depois da confirmação; a turma é só deste
 * teste, e a consulta é filtrada por ela. Ao terminar, o teste apaga tudo o que criou ({@link #limpar()}).
 */
@SpringBootTest
@Import(InfraestruturaDeTeste.class)
class MetricasDeUmaAulaTest {

    private static final Duration ESPERA = Duration.ofSeconds(20);

    @Autowired
    private InicioDeSessao inicio;

    @Autowired
    private AplicacaoDoQuiz quiz;

    @Autowired
    private ControlesDaSessao controles;

    @Autowired
    private RegistroDeSinalizacao sinalizacoes;

    @Autowired
    private TriagemDeSinalizacoes triagem;

    @Autowired
    private ExclusaoDasConversas exclusao;

    @Autowired
    private ConsultaDasMetricas consulta;

    @Autowired
    private TransactionTemplate transacao;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private StringRedisTemplate redis;

    /** O que o teste criou, para a limpeza; nulos até serem criados, se o teste parar antes. */
    private Long professoraId;
    private Long curadoraId;
    private Long cenarioId;
    private Long versaoId;
    private Long turma;
    private Long sessao;
    private Long meta;
    private Long sinalizacao;
    /** A habilidade dos dados de teste; só sai se o teste a pôs no catálogo. */
    private static final String HABILIDADE = "EF08HI03";
    private boolean habilidadeJaExistia = true;

    /**
     * Apaga tudo o que o teste confirmou no banco compartilhado, depois de os ouvintes terminarem: um ouvinte atrasado
     * gravaria de novo, ou falharia na chave estrangeira. O que os gatilhos de imutabilidade não deixam apagar (a
     * versão aprovada e o quiz dela, RN-08; o log de auditoria da triagem e da suspensão, RN-35) sai pela
     * {@link LimpezaSemGatilhos}, junto com o cenário, a cópia da sinalização em Cenários e as duas usuárias. A
     * habilidade do catálogo fica, sem a ligação com a versão.
     */
    @AfterEach
    void limpar() {
        SecurityContextHolder.clearContext();
        if (sessao != null) {
            await().atMost(ESPERA).until(this::ouvintesTerminaram);
            jdbc.update("DELETE FROM metrica_quiz WHERE sessao_id = ?", sessao);
            jdbc.update("DELETE FROM metrica_sessao WHERE sessao_id = ?", sessao);
            jdbc.update("DELETE FROM resultado_quiz WHERE sessao_id = ?", sessao);
            jdbc.update("DELETE FROM evento_sessao WHERE sessao_id = ?", sessao);
            jdbc.update("DELETE FROM mensagem WHERE sessao_id = ?", sessao);
            if (sinalizacao != null) {
                jdbc.update("DELETE FROM metrica_sinalizacao WHERE sinalizacao_id = ?", sinalizacao);
                jdbc.update("DELETE FROM sinalizacao WHERE id = ?", sinalizacao);
            }
            jdbc.update("DELETE FROM sessao WHERE id = ?", sessao);
            if (meta != null) {
                jdbc.update("DELETE FROM resposta_ia_meta WHERE id = ?", meta);
            }
            // As publicações deste teste, no registro do Spring Modulith.
            jdbc.update("DELETE FROM event_publication WHERE " + DESTE_TESTE, padroes());
            redis.delete("sessao:" + sessao + ":estado");
        }
        if (turma != null) {
            jdbc.update("DELETE FROM turma WHERE id = ?", turma);
        }
        if (versaoId != null) {
            jdbc.update("DELETE FROM metrica_versao WHERE versao_id = ?", versaoId);
        }
        LimpezaSemGatilhos.apagar(jdbc, transacao, banco -> {
            if (cenarioId != null) {
                LimpezaSemGatilhos.apagarCenarios(banco, cenarioId);
            }
            LimpezaSemGatilhos.apagarUsuarios(banco, professoraId, curadoraId);
        });
        if (!habilidadeJaExistia) {
            LimpezaSemGatilhos.apagarHabilidadeSemUso(jdbc, HABILIDADE);
        }

        assertThat(jdbc.queryForObject("""
                SELECT (SELECT count(*) FROM sessao WHERE id = ?) + (SELECT count(*) FROM turma WHERE id = ?)
                     + (SELECT count(*) FROM sinalizacao WHERE id = ?) + (SELECT count(*) FROM metrica_sessao WHERE sessao_id = ?)
                     + (SELECT count(*) FROM metrica_quiz WHERE sessao_id = ?)
                     + (SELECT count(*) FROM metrica_sinalizacao WHERE sinalizacao_id = ?)
                     + (SELECT count(*) FROM metrica_versao WHERE versao_id = ?)
                     + (SELECT count(*) FROM cenario WHERE id = ?) + (SELECT count(*) FROM cenario_versao WHERE cenario_id = ?)
                     + (SELECT count(*) FROM versao_habilidade WHERE cenario_versao_id = ?)
                     + (SELECT count(*) FROM questao WHERE cenario_versao_id = ?)
                     + (SELECT count(*) FROM sinalizacao_do_cenario WHERE cenario_id = ?)
                     + (SELECT count(*) FROM usuario WHERE id IN (?, ?))
                     + (SELECT count(*) FROM log_auditoria WHERE usuario_id IN (?, ?))""",
                Integer.class, sessao, turma, sinalizacao, sessao, sessao, sinalizacao, versaoId, cenarioId, cenarioId,
                versaoId, versaoId, cenarioId, professoraId, curadoraId, professoraId, curadoraId))
                .as("nada do que o teste criou fica no banco").isZero();
        assertThat(habilidadeJaExistia || !LimpezaSemGatilhos.habilidadeExiste(jdbc, HABILIDADE))
                .as("a habilidade que o teste pôs no catálogo").isTrue();
    }

    /** Os eventos deste teste: os da sessão, os da sinalização e a suspensão do cenário que a triagem causou. */
    private static final String DESTE_TESTE =
            "serialized_event LIKE ? OR serialized_event LIKE ? OR serialized_event LIKE ?";

    private Object[] padroes() {
        return new Object[] {
            "%\"sessaoId\":" + sessao + ",%",
            "%\"sinalizacaoId\":" + sinalizacao + ",%",
            "%\"cenarioId\":" + cenarioId + ",%"
        };
    }

    /**
     * Todas as entregas dos eventos deste teste terminaram, inclusive as da suspensão, que Cenários publica ao
     * receber a triagem: a triagem já foi entregue aos dois ouvintes (Cenários e Métricas), e a suspensão, aos dois
     * dela (Sessões e Auditoria).
     */
    private boolean ouvintesTerminaram() {
        Integer pendentes = jdbc.queryForObject(
                "SELECT count(*) FROM event_publication WHERE completion_date IS NULL AND (" + DESTE_TESTE + ")",
                Integer.class, padroes());
        Integer triagens = jdbc.queryForObject("""
                SELECT count(*) FROM event_publication WHERE completion_date IS NOT NULL
                  AND event_type LIKE '%.SinalizacaoTriada' AND serialized_event LIKE ?""",
                Integer.class, "%\"sinalizacaoId\":" + sinalizacao + ",%");
        Integer suspensoes = jdbc.queryForObject("""
                SELECT count(*) FROM event_publication WHERE completion_date IS NOT NULL
                  AND event_type LIKE '%.CenarioSuspenso' AND serialized_event LIKE ?""",
                Integer.class, "%\"cenarioId\":" + cenarioId + ",%");
        return pendentes == 0 && (sinalizacao == null || (triagens >= 2 && suspensoes >= 2));
    }

    @Test
    void aulaChegaAsMetricasEATaxaSobreviveAExclusaoDasConversas() {
        habilidadeJaExistia = LimpezaSemGatilhos.habilidadeExiste(jdbc, HABILIDADE);
        var dados = new DadosDeSessao(jdbc);
        String professora = dados.usuario("PROFESSOR");
        String curadora = dados.usuario("CURADOR");
        professoraId = dados.idDe(professora);
        curadoraId = dados.idDe(curadora);
        VersaoNoBanco cenario = dados.cenarioAprovadoComQuiz(professoraId, curadoraId);
        cenarioId = cenario.cenarioId();
        versaoId = cenario.versaoId();
        // A versão foi aprovada direto no banco, sem o CenarioAprovado: entra nas métricas como o backfill a poria.
        jdbc.update("INSERT INTO metrica_versao VALUES (?, ?, now()) ON CONFLICT DO NOTHING",
                cenario.versaoId(), cenario.cenarioId());
        turma = dados.turma();

        entrar(professora, "ROLE_PROFESSOR");
        sessao = inicio.iniciar(turma, cenario.cenarioId()).id();
        long resposta = perguntaERespostaGravadas(sessao);
        // Moderada: a grave do professor suspenderia o cenário na hora (RN-23a) e pausaria a sessão no meio do teste.
        sinalizacao = sinalizacoes.sinalizar(
                sessao, resposta, TipoDeErro.ERRO_HISTORICO, GravidadePercebida.MODERADA, "O voo foi em 1906.");
        quiz.registrar(sessao, new ResultadoDoQuiz(25, List.of(
                new RespostasDaQuestao(1, List.of(18, 4, 2, 1)), new RespostasDaQuestao(2, List.of(10, 10, 3, 2)))));
        controles.encerrar(sessao, ParticipacaoDaTurma.registrada(new NotaDeEngajamento(4)));
        entrar(curadora, "ROLE_CURADOR");
        triagem.confirmar(sinalizacao, GravidadeFinal.GRAVE);

        var daTurma = new FiltroDasMetricas(null, null, turma, null, null);
        // Na mesma thread: a consulta exige o usuário logado, que fica na thread do teste.
        await().atMost(ESPERA).pollInSameThread().until(() -> consulta.total(daTurma).disponivel().taxaDeErros().confirmadas() == 1
                && consulta.total(daTurma).disponivel().simulacao().quiz().sessoes() == 1);
        Indicadores antes = consulta.total(daTurma).disponivel();

        assertThat(antes.simulacao().engajamento()).isEqualTo(new Engajamento(1, List.of(0, 0, 0, 1, 0)));
        assertThat(antes.simulacao().uso().perguntasDaTurma()).isEqualTo(1);
        assertThat(antes.simulacao().uso().respostasDaIa()).isEqualTo(1);
        assertThat(antes.simulacao().quiz()).isEqualTo(new DesempenhoNoQuiz(1, 25, 50, 28));
        assertThat(antes.taxaDeErros()).isEqualTo(new TaxaDeErros(1, 1, 0));
        assertThat(antes.taxaDeErros().taxa().valor()).contains(new BigDecimal("1.0000"));
        assertThat(antes.fora()).isEqualTo(ForaDasMetricas.nada());

        // RN-33: o job apaga as mensagens da sessão encerrada; a taxa usa os contadores da sessão, e não as mensagens.
        int apagadas = transacao.execute(status -> exclusao.apagarMensagens(sessao));
        assertThat(apagadas).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM mensagem WHERE sessao_id = ?", Integer.class, sessao))
                .isZero();

        assertThat(consulta.total(daTurma).disponivel()).isEqualTo(antes);
    }

    /** Como a conversa grava: a pergunta da turma e a resposta da IA com os metadados (RNF-10). */
    private long perguntaERespostaGravadas(long sessao) {
        Instant agora = Instant.now().truncatedTo(ChronoUnit.MICROS);
        new DadosDeSessao(jdbc).mensagem(sessao, "TURMA", "Quando foi o primeiro voo?", agora.minusSeconds(10));
        meta = jdbc.queryForObject("""
                INSERT INTO resposta_ia_meta (provedor, modelo, versao_prompt) VALUES ('openai', 'gpt-6.1-terra',
                'personagem-v1') RETURNING id""", Long.class);
        return jdbc.queryForObject("""
                INSERT INTO mensagem (sessao_id, autoria, texto, resposta_ia_meta_id, criado_em)
                VALUES (?, 'IA', 'Voei em 1901, em Paris.', ?, ?) RETURNING id""",
                Long.class, sessao, meta, agora.minusSeconds(5).atOffset(ZoneOffset.UTC));
    }

    private static void entrar(String email, String perfil) {
        SecurityContextHolder.getContext().setAuthentication(new TestingAuthenticationToken(email, null, perfil));
    }
}
