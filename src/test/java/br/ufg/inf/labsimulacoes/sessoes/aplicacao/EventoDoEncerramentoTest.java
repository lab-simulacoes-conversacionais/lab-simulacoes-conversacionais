package br.ufg.inf.labsimulacoes.sessoes.aplicacao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import br.ufg.inf.labsimulacoes.InfraestruturaDeTeste;
import br.ufg.inf.labsimulacoes.eventos.SessaoEncerrada;
import br.ufg.inf.labsimulacoes.sessoes.DadosDeSessao;
import br.ufg.inf.labsimulacoes.sessoes.DadosDeSessao.VersaoNoBanco;
import br.ufg.inf.labsimulacoes.sessoes.dominio.NotaDeEngajamento;
import br.ufg.inf.labsimulacoes.sessoes.dominio.ParticipacaoDaTurma;
import br.ufg.inf.labsimulacoes.sessoes.dominio.SessaoJaEncerrada;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.Timestamp;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * RF-29: o evento {@link SessaoEncerrada} sai na transação do encerramento, pelo registro de publicação do Spring
 * Modulith, com os valores gravados na sessão.
 *
 * <p>O registro guarda uma publicação por ouvinte transacional. Para não depender de quem escuta em outros
 * módulos (Métricas escuta desde o RF-31), este teste registra um ouvinte vazio, só dele ({@link OuvinteDeTeste}),
 * e confere só as publicações para ele: a linha em {@code event_publication} é gravada dentro da transação do
 * encerramento e some junto num rollback, o que prova a atomicidade. Por causa do ouvinte, o teste tem um contexto
 * só dele.
 */
@SpringBootTest(properties = "lab.teste.contexto=evento-do-encerramento")
@Import({InfraestruturaDeTeste.class, EventoDoEncerramentoTest.OuvinteDeTeste.class})
class EventoDoEncerramentoTest {

    @Autowired
    private InicioDeSessao inicio;

    @Autowired
    private ControlesDaSessao controles;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private TransactionTemplate transacao;

    @Autowired
    private ObjectMapper json;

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

    /** (a) Uma publicação, com os mesmos valores gravados na sessão. */
    @Test
    void encerramentoComNotaPublicaOEventoComOsValoresDoBanco() {
        long id = inicio.iniciar(turma, cenario.cenarioId()).id();
        dados.mensagem(id, "TURMA", "Quem é você?");
        dados.mensagem(id, "IA", "Sou Santos Dumont.");
        dados.mensagem(id, "TURMA", "E o 14-bis?");

        controles.encerrar(id, ParticipacaoDaTurma.registrada(new NotaDeEngajamento(4)));

        List<SessaoEncerrada> publicados = publicados(id);
        assertThat(publicados).containsExactly(doBanco(id));
        assertThat(publicados.getFirst().tipo()).isEqualTo(SessaoEncerrada.Tipo.SIMULACAO);
        assertThat(publicados.getFirst().engajamento()).isEqualTo(4);
        assertThat(publicados.getFirst().perguntasDaTurma()).isEqualTo(2);
        assertThat(publicados.getFirst().respostasDaIa()).isEqualTo(1);
    }

    /** RN-28: sem a nota, o evento sai do mesmo jeito, com o engajamento nulo; quem escuta decide. */
    @Test
    void encerramentoSemNotaPublicaComEngajamentoNulo() {
        long id = inicio.iniciar(turma, cenario.cenarioId()).id();
        dados.mensagem(id, "TURMA", "Quem é você?");

        controles.encerrar(id, ParticipacaoDaTurma.naoRegistrada());

        List<SessaoEncerrada> publicados = publicados(id);
        assertThat(publicados).containsExactly(doBanco(id));
        assertThat(publicados.getFirst().engajamento()).isNull();
        assertThat(publicados.getFirst().perguntasDaTurma()).isEqualTo(1);
    }

    /** RF-30: a sessão de controle publica o mesmo evento, com o tipo, para a comparação (RN-30). */
    @Test
    void encerramentoDaSessaoDeControlePublicaOTipo() {
        VersaoNoBanco comQuiz = dados.cenarioAprovadoComQuiz(
                dados.idDe(dados.usuario("PROFESSOR")), dados.idDe(dados.usuario("CURADOR")));
        long id = inicio.iniciarControle(turma, comQuiz.cenarioId()).id();

        controles.encerrar(id, ParticipacaoDaTurma.registrada(new NotaDeEngajamento(3)));

        List<SessaoEncerrada> publicados = publicados(id);
        assertThat(publicados).containsExactly(doBanco(id));
        assertThat(publicados.getFirst().tipo()).isEqualTo(SessaoEncerrada.Tipo.CONTROLE);
        assertThat(publicados.getFirst().perguntasDaTurma()).isZero();
        assertThat(publicados.getFirst().respostasDaIa()).isZero();
    }

    /** (b) Desfeita a transação, não fica nem a sessão encerrada nem a publicação. */
    @Test
    void encerramentoDesfeitoNaoPublica() {
        long id = inicio.iniciar(turma, cenario.cenarioId()).id();

        transacao.executeWithoutResult(status -> {
            controles.encerrar(id, ParticipacaoDaTurma.registrada(new NotaDeEngajamento(4)));
            assertThat(linhasDaPublicacao(id)).as("dentro da transação").hasSize(1);
            status.setRollbackOnly();
        });

        assertThat(jdbc.queryForObject("SELECT status FROM sessao WHERE id = ?", String.class, id))
                .isEqualTo("EM_ANDAMENTO");
        assertThat(linhasDaPublicacao(id)).isEmpty();
    }

    /** (c) RN-19: a segunda tentativa é recusada e não publica de novo. */
    @Test
    void encerrarDuasVezesPublicaUmaVezSo() {
        long id = inicio.iniciar(turma, cenario.cenarioId()).id();
        controles.encerrar(id, ParticipacaoDaTurma.registrada(new NotaDeEngajamento(4)));

        assertThatThrownBy(() -> controles.encerrar(id, ParticipacaoDaTurma.naoRegistrada()))
                .isInstanceOf(SessaoJaEncerrada.class);

        assertThat(publicados(id)).containsExactly(doBanco(id));
    }

    /** (e) A sessão encerrada antes do RF-29, sem contadores, não é encerrada de novo nem publica nada. */
    @Test
    void sessaoEncerradaAntesDoRf29NaoPublica() {
        long id = inicio.iniciar(turma, cenario.cenarioId()).id();
        jdbc.update("UPDATE sessao SET status = 'ENCERRADA', encerrada_em = now() WHERE id = ?", id);

        assertThatThrownBy(() -> controles.encerrar(id, ParticipacaoDaTurma.registrada(new NotaDeEngajamento(3))))
                .isInstanceOf(SessaoJaEncerrada.class);

        assertThat(linhasDaPublicacao(id)).isEmpty();
        assertThat(jdbc.queryForObject("SELECT engajamento IS NULL AND perguntas_turma IS NULL FROM sessao WHERE id = ?",
                        Boolean.class, id))
                .isTrue();
    }

    // ---------------------------------------------------------------------------------------------

    /** As publicações do evento desta sessão, lidas do registro do Spring Modulith. */
    private List<SessaoEncerrada> publicados(long sessaoId) {
        return linhasDaPublicacao(sessaoId).stream().map(this::lerEvento).toList();
    }

    /** As publicações para o ouvinte deste teste; as de outros módulos ficam de fora. */
    private List<String> linhasDaPublicacao(long sessaoId) {
        return jdbc.queryForList("""
                SELECT serialized_event FROM event_publication
                WHERE event_type = ? AND listener_id LIKE '%OuvinteDeTeste%' AND serialized_event LIKE ?""",
                String.class, SessaoEncerrada.class.getName(), "%\"sessaoId\":" + sessaoId + ",%");
    }

    private SessaoEncerrada lerEvento(String serializado) {
        try {
            return json.readValue(serializado, SessaoEncerrada.class);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    /** O evento esperado, montado só com o que está gravado na sessão. */
    private SessaoEncerrada doBanco(long sessaoId) {
        return jdbc.queryForObject("""
                SELECT id, cenario_versao_id, turma_id, professor_id, tipo, engajamento::int AS engajamento,
                       perguntas_turma, respostas_ia, duracao_efetiva_seg, tempo_pausa_seg, iniciada_em, encerrada_em
                FROM sessao WHERE id = ?""",
                (linha, numero) -> new SessaoEncerrada(
                        linha.getLong("id"),
                        linha.getLong("cenario_versao_id"),
                        linha.getLong("turma_id"),
                        linha.getLong("professor_id"),
                        SessaoEncerrada.Tipo.valueOf(linha.getString("tipo")),
                        linha.getObject("engajamento", Integer.class),
                        linha.getInt("perguntas_turma"),
                        linha.getInt("respostas_ia"),
                        linha.getInt("duracao_efetiva_seg"),
                        linha.getInt("tempo_pausa_seg"),
                        linha.getObject("iniciada_em", Timestamp.class).toInstant(),
                        linha.getObject("encerrada_em", Timestamp.class).toInstant()),
                sessaoId);
    }

    /** Só para o registro de publicação guardar o evento; não faz nada com ele. */
    static class OuvinteDeTeste {

        @ApplicationModuleListener
        void aoEncerrar(SessaoEncerrada evento) {
            // Vazio: o teste olha a publicação, e não o que um ouvinte faria.
        }
    }
}
