package br.ufg.inf.labsimulacoes.sessoes.infraestrutura;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import br.ufg.inf.labsimulacoes.InfraestruturaDeTeste;
import br.ufg.inf.labsimulacoes.sessoes.DadosDeSessao;
import br.ufg.inf.labsimulacoes.sessoes.dominio.EstadoDaSessao;
import br.ufg.inf.labsimulacoes.sessoes.dominio.EventoDaSessao;
import br.ufg.inf.labsimulacoes.sessoes.dominio.HistoricoDaSessao;
import br.ufg.inf.labsimulacoes.sessoes.dominio.MensagemExibida;
import br.ufg.inf.labsimulacoes.sessoes.dominio.MotivoDaPausa;
import br.ufg.inf.labsimulacoes.sessoes.dominio.NotaDeEngajamento;
import br.ufg.inf.labsimulacoes.sessoes.dominio.RegistroDoEncerramento;
import br.ufg.inf.labsimulacoes.sessoes.dominio.Sessao;
import br.ufg.inf.labsimulacoes.sessoes.dominio.SessaoComparavel;
import br.ufg.inf.labsimulacoes.sessoes.dominio.SessaoJaEncerrada;
import br.ufg.inf.labsimulacoes.sessoes.dominio.Sessoes;
import br.ufg.inf.labsimulacoes.sessoes.dominio.StatusDaSessao;
import br.ufg.inf.labsimulacoes.sessoes.dominio.TipoDaSessao;
import br.ufg.inf.labsimulacoes.sessoes.dominio.TurmaComSessaoEmAndamento;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.InvalidDataAccessApiUsageException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

/** Sessões e eventos no PostgreSQL real (RN-10, RN-19, RNF-04). Cada teste desfaz o que gravou. */
@SpringBootTest
@Import(InfraestruturaDeTeste.class)
@Transactional
class SessoesJdbcTest {

    private static final Instant AGORA = Instant.now().truncatedTo(ChronoUnit.MICROS);

    @Autowired
    private Sessoes sessoes;

    @Autowired
    private JdbcTemplate jdbc;

    private DadosDeSessao dados;
    private long professor;
    private long turma;
    private long versao;

    @BeforeEach
    void prepararProfessorTurmaECenario() {
        dados = new DadosDeSessao(jdbc);
        professor = dados.idDe(dados.usuario("PROFESSOR"));
        long curador = dados.idDe(dados.usuario("CURADOR"));
        turma = dados.turma();
        versao = dados.cenarioAprovado(professor, curador).versaoId();
    }

    @Test
    void sessaoGravadaEhLidaIgual() {
        Sessao salva = sessoes.salvar(Sessao.iniciar(professor, turma, versao, 25, AGORA));

        assertThat(salva.id()).isNotNull();
        assertThat(sessoes.buscar(salva.id())).contains(salva);
        assertThat(sessoes.buscarParaAlterar(salva.id())).contains(salva);
        assertThat(sessoes.buscar(salva.id()).orElseThrow().limiteDePerguntas()).isEqualTo(25);
        assertThat(jdbc.queryForObject("SELECT tipo FROM sessao WHERE id = ?", String.class, salva.id()))
                .isEqualTo("SIMULACAO");
    }

    @Test
    void tipoDaSessaoEhGravadoELido() {
        Sessao controle = sessoes.salvar(new Sessao(null, professor, turma, versao, TipoDaSessao.CONTROLE, 25,
                StatusDaSessao.EM_ANDAMENTO, null, AGORA, null));

        assertThat(sessoes.buscar(controle.id())).contains(controle);
        assertThat(jdbc.queryForObject("SELECT tipo FROM sessao WHERE id = ?", String.class, controle.id()))
                .isEqualTo("CONTROLE");
    }

    @Test
    void mudancaDeEstadoEhGravada() {
        Sessao salva = sessoes.salvar(Sessao.iniciar(professor, turma, versao, 40, AGORA));

        Sessao pausada = sessoes.salvar(salva.pausar(MotivoDaPausa.CENARIO_SUSPENSO, AGORA).sessao());
        assertThat(sessoes.buscar(salva.id())).contains(pausada);

        Sessao encerrada = sessoes.salvar(pausada.encerrar(AGORA.plusSeconds(60)));
        assertThat(sessoes.buscar(salva.id())).contains(encerrada);
        assertThat(encerrada.status()).isEqualTo(StatusDaSessao.ENCERRADA);
    }

    /** RF-29: o status, a data, a nota e os contadores saem num único comando. */
    @Test
    void encerramentoGravaANotaEOsContadores() {
        Sessao salva = sessoes.salvar(Sessao.iniciar(professor, turma, versao, 40, AGORA));
        Sessao encerrada = salva.encerrar(AGORA.plusSeconds(90));

        sessoes.registrarEncerramento(encerrada, new RegistroDoEncerramento(new NotaDeEngajamento(5), 3, 2, 80, 10));

        assertThat(sessoes.buscar(salva.id())).contains(encerrada);
        assertThat(jdbc.queryForMap("""
                SELECT engajamento::int AS engajamento, perguntas_turma, respostas_ia, duracao_efetiva_seg,
                       tempo_pausa_seg
                FROM sessao WHERE id = ?""", salva.id()))
                .containsEntry("engajamento", 5)
                .containsEntry("perguntas_turma", 3)
                .containsEntry("respostas_ia", 2)
                .containsEntry("duracao_efetiva_seg", 80)
                .containsEntry("tempo_pausa_seg", 10);
    }

    /**
     * RN-30: só as encerradas, de qualquer tipo, com a nota e o quiz como estão no banco. O quiz registrado é
     * conferido com a contagem gravada no teste da sessão de controle, que tem uma versão com quiz.
     */
    @Test
    void encerradasParaComparacaoTrazemOTipoEANota() {
        Sessao aberta = sessoes.salvar(Sessao.iniciar(professor, dados.turma(), versao, 40, AGORA));
        Sessao comNota = encerrar(Sessao.iniciar(professor, dados.turma(), versao, 40, AGORA), new NotaDeEngajamento(4));
        Sessao controleSemNota = encerrar(
                new Sessao(null, professor, dados.turma(), versao, TipoDaSessao.CONTROLE, 40,
                        StatusDaSessao.EM_ANDAMENTO, null, AGORA, null),
                null);

        assertThat(sessoes.encerradasParaComparacao())
                .filteredOn(sessao -> sessao.versaoId() == versao)
                .containsExactly(
                        new SessaoComparavel(comNota.id(), versao, comNota.turmaId(), TipoDaSessao.SIMULACAO, true,
                                false),
                        new SessaoComparavel(controleSemNota.id(), versao, controleSemNota.turmaId(),
                                TipoDaSessao.CONTROLE, false, false))
                .noneMatch(sessao -> sessao.sessaoId() == aberta.id());
    }

    private Sessao encerrar(Sessao nova, NotaDeEngajamento nota) {
        Sessao encerrada = sessoes.salvar(nova).encerrar(AGORA.plusSeconds(60));
        sessoes.registrarEncerramento(encerrada, new RegistroDoEncerramento(nota, 0, 0, 60, 0));
        return encerrada;
    }

    @Test
    void encerramentoSoGravaASessaoEncerradaEUmaVezSo() {
        Sessao salva = sessoes.salvar(Sessao.iniciar(professor, turma, versao, 40, AGORA));
        var registro = new RegistroDoEncerramento(null, 0, 0, 60, 0);

        // O @Repository traduz o IllegalArgumentException, como nos outros guardas desta classe.
        assertThatThrownBy(() -> sessoes.registrarEncerramento(salva, registro))
                .isInstanceOf(InvalidDataAccessApiUsageException.class)
                .hasMessageContaining("ainda não foi encerrada");
        sessoes.registrarEncerramento(salva.encerrar(AGORA.plusSeconds(60)), registro);
        assertThatThrownBy(() -> sessoes.registrarEncerramento(salva.encerrar(AGORA.plusSeconds(120)), registro))
                .isInstanceOf(SessaoJaEncerrada.class);
    }

    @Test
    void respostaDepoisDoEncerramentoSoSomaNaSessaoComContadores() {
        Sessao aberta = sessoes.salvar(Sessao.iniciar(professor, turma, versao, 40, AGORA));
        assertThat(sessoes.somarRespostaDepoisDoEncerramento(aberta.id())).as("aberta").isFalse();
        sessoes.registrarEncerramento(aberta.encerrar(AGORA.plusSeconds(60)), new RegistroDoEncerramento(null, 1, 1, 60, 0));

        assertThat(sessoes.somarRespostaDepoisDoEncerramento(aberta.id())).isTrue();
        assertThat(jdbc.queryForObject("SELECT respostas_ia FROM sessao WHERE id = ?", Integer.class, aberta.id()))
                .isEqualTo(2);

        Sessao antiga = sessoes.salvar(Sessao.iniciar(professor, dados.turma(), versao, 40, AGORA));
        sessoes.salvar(antiga.encerrar(AGORA.plusSeconds(60)));
        assertThat(sessoes.somarRespostaDepoisDoEncerramento(antiga.id())).as("sem contadores").isFalse();
        assertThat(jdbc.queryForObject("SELECT respostas_ia FROM sessao WHERE id = ?", Integer.class, antiga.id()))
                .isNull();
    }

    /** O resumo lê o registro gravado; a sessão aberta e a encerrada antes do RF-29 não têm registro. */
    @Test
    void registroDoEncerramentoELidoComoFoiGravado() {
        Sessao aberta = sessoes.salvar(Sessao.iniciar(professor, turma, versao, 40, AGORA));
        assertThat(sessoes.registroDoEncerramento(aberta.id())).as("aberta").isEmpty();

        var comNota = new RegistroDoEncerramento(new NotaDeEngajamento(2), 4, 3, 900, 120);
        sessoes.registrarEncerramento(aberta.encerrar(AGORA.plusSeconds(1020)), comNota);
        assertThat(sessoes.registroDoEncerramento(aberta.id())).contains(comNota);

        Sessao semNota = sessoes.salvar(Sessao.iniciar(professor, dados.turma(), versao, 40, AGORA));
        var semRegistro = new RegistroDoEncerramento(null, 0, 0, 60, 0);
        sessoes.registrarEncerramento(semNota.encerrar(AGORA.plusSeconds(60)), semRegistro);
        assertThat(sessoes.registroDoEncerramento(semNota.id())).contains(semRegistro);

        Sessao antiga = sessoes.salvar(Sessao.iniciar(professor, dados.turma(), versao, 40, AGORA));
        sessoes.salvar(antiga.encerrar(AGORA.plusSeconds(60)));
        assertThat(sessoes.registroDoEncerramento(antiga.id())).as("antes do RF-29").isEmpty();
        assertThat(sessoes.registroDoEncerramento(-1)).as("inexistente").isEmpty();
    }

    @Test
    void contaSoAsRespostasDaIa() {
        Sessao salva = sessoes.salvar(Sessao.iniciar(professor, turma, versao, 40, AGORA));
        dados.mensagem(salva.id(), "TURMA", "Quem é você?");
        dados.mensagem(salva.id(), "IA", "Sou Santos Dumont.");
        dados.mensagem(salva.id(), "TURMA", "E o 14-bis?");

        assertThat(sessoes.contarRespostasDaIa(salva.id())).isEqualTo(1);
    }

    @Test
    void sessaoInexistenteVemVazia() {
        assertThat(sessoes.buscar(-1)).isEmpty();
        assertThat(sessoes.historico(-1, 20)).isEmpty();
    }

    /** RN-10: o índice único recusa a segunda sessão em andamento da turma. */
    @Test
    void indiceDoBancoImpedeDuasSessoesEmAndamentoNaTurma() {
        sessoes.salvar(Sessao.iniciar(professor, turma, versao, 40, AGORA));

        assertThat(sessoes.temSessaoEmAndamento(turma)).isTrue();
        assertThatThrownBy(() -> sessoes.salvar(Sessao.iniciar(professor, turma, versao, 40, AGORA)))
                .isInstanceOf(TurmaComSessaoEmAndamento.class);
    }

    /** Pausada e encerrada não contam como em andamento (RN-10, decisão da issue #12). */
    @Test
    void pausadaEEncerradaNaoContamComoEmAndamento() {
        Sessao primeira = sessoes.salvar(Sessao.iniciar(professor, turma, versao, 40, AGORA));
        sessoes.salvar(primeira.pausar(MotivoDaPausa.MANUAL, AGORA).sessao());

        assertThat(sessoes.temSessaoEmAndamento(turma)).isFalse();
        Sessao segunda = sessoes.salvar(Sessao.iniciar(professor, turma, versao, 40, AGORA));
        sessoes.salvar(segunda.encerrar(AGORA));
        assertThat(sessoes.temSessaoEmAndamento(turma)).isFalse();
    }

    /** O índice também vale ao retomar: a pausada não volta se outra estiver em andamento. */
    @Test
    void retomarComOutraEmAndamentoERecusadoPeloBanco() {
        Sessao pausada = sessoes.salvar(
                sessoes.salvar(Sessao.iniciar(professor, turma, versao, 40, AGORA)).pausar(MotivoDaPausa.MANUAL, AGORA).sessao());
        sessoes.salvar(Sessao.iniciar(professor, turma, versao, 40, AGORA));

        assertThatThrownBy(() -> sessoes.salvar(pausada.retomar(AGORA).sessao()))
                .isInstanceOf(TurmaComSessaoEmAndamento.class);
    }

    /** RNF-04: eventos, contador e mensagens desde o último reinício reconstroem o estado. */
    @Test
    void historicoTrazEventosContadorEMensagensDesdeOReinicio() {
        Sessao sessao = sessoes.salvar(Sessao.iniciar(professor, turma, versao, 40, AGORA));
        dados.mensagem(sessao.id(), "TURMA", "Antes do reinício", AGORA.minusSeconds(30));
        dados.mensagem(sessao.id(), "IA", "Resposta antes do reinício", AGORA.minusSeconds(29));
        sessoes.registrar(sessao.id(), EventoDaSessao.pausa(MotivoDaPausa.MANUAL, AGORA.minusSeconds(20)));
        sessoes.registrar(sessao.id(), EventoDaSessao.retomada(AGORA.minusSeconds(10)));
        Instant reinicio = AGORA.minusSeconds(5);
        sessoes.registrar(sessao.id(), EventoDaSessao.reinicio(reinicio));
        dados.mensagem(sessao.id(), "TURMA", "Depois do reinício", AGORA.minusSeconds(4));
        dados.mensagem(sessao.id(), "IA", "Resposta depois do reinício", AGORA.minusSeconds(3));

        HistoricoDaSessao historico = sessoes.historico(sessao.id(), EstadoDaSessao.MENSAGENS_GUARDADAS).orElseThrow();

        assertThat(historico.sessao()).isEqualTo(sessao);
        assertThat(historico.eventos()).containsExactly(
                EventoDaSessao.pausa(MotivoDaPausa.MANUAL, AGORA.minusSeconds(20)),
                EventoDaSessao.retomada(AGORA.minusSeconds(10)),
                EventoDaSessao.reinicio(reinicio));
        assertThat(historico.perguntasDaTurma()).isEqualTo(2);
        assertThat(historico.mensagensDesdeOReinicio()).extracting(MensagemExibida::texto)
                .containsExactly("Depois do reinício", "Resposta depois do reinício");
        assertThat(historico.mensagensDesdeOReinicio()).extracting(MensagemExibida::autoria)
                .containsExactly(MensagemExibida.Autoria.TURMA, MensagemExibida.Autoria.IA);
    }

    /** RN-11 e RNF-10: autoria genérica, e a resposta da IA aponta para os metadados dela. */
    @Test
    void mensagensGravadasVoltamNoHistorico() {
        Sessao sessao = sessoes.salvar(Sessao.iniciar(professor, turma, versao, 40, AGORA));
        long metadados = jdbc.queryForObject("""
                INSERT INTO resposta_ia_meta (provedor, modelo, versao_prompt) VALUES ('openai', 'm', 'v1')
                RETURNING id""", Long.class);
        var pergunta = new MensagemExibida(MensagemExibida.Autoria.TURMA, "Quem é você?", AGORA.plusSeconds(1));
        var resposta = new MensagemExibida(MensagemExibida.Autoria.IA, "Sou Santos Dumont.", AGORA.plusSeconds(3));

        sessoes.registrarMensagem(sessao.id(), pergunta, null);
        sessoes.registrarMensagem(sessao.id(), resposta, metadados);

        HistoricoDaSessao historico = sessoes.historico(sessao.id(), EstadoDaSessao.MENSAGENS_GUARDADAS).orElseThrow();
        assertThat(historico.mensagensDesdeOReinicio()).containsExactly(pergunta, resposta);
        assertThat(historico.perguntasDaTurma()).isEqualTo(1);
        assertThat(jdbc.queryForObject(
                "SELECT resposta_ia_meta_id FROM mensagem WHERE sessao_id = ? AND autoria = 'IA'", Long.class, sessao.id()))
                .isEqualTo(metadados);
    }

    @Test
    void soARespostaDaIaTemMetadados() {
        Sessao sessao = sessoes.salvar(Sessao.iniciar(professor, turma, versao, 40, AGORA));
        var pergunta = new MensagemExibida(MensagemExibida.Autoria.TURMA, "Quem é você?", AGORA);
        var resposta = new MensagemExibida(MensagemExibida.Autoria.IA, "Sou Santos Dumont.", AGORA);

        // O @Repository traduz a IllegalArgumentException para a hierarquia de exceções do Spring.
        assertThatThrownBy(() -> sessoes.registrarMensagem(sessao.id(), pergunta, 1L))
                .hasRootCauseInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("RNF-10");
        assertThatThrownBy(() -> sessoes.registrarMensagem(sessao.id(), resposta, null))
                .hasRootCauseInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("RNF-10");
    }

    /**
     * RN-20: a marca vai na pergunta que estava sendo respondida, mesmo que outra tenha entrado depois
     * dela, como quando a sessão é reiniciada durante a resposta (RN-19).
     */
    @Test
    void marcaARespostaBloqueadaNaPerguntaRespondida() {
        Sessao sessao = sessoes.salvar(Sessao.iniciar(professor, turma, versao, 40, AGORA));
        dados.mensagem(sessao.id(), "TURMA", "Respondida", AGORA.plusSeconds(5));
        dados.mensagem(sessao.id(), "TURMA", "Depois do reinício", AGORA.plusSeconds(10));

        assertThat(sessoes.marcarRespostaBloqueada(sessao.id(), pergunta("Respondida", AGORA.plusSeconds(5)))).isTrue();

        assertThat(jdbc.queryForList(
                        "SELECT texto FROM mensagem WHERE sessao_id = ? AND resposta_bloqueada", String.class, sessao.id()))
                .containsExactly("Respondida");
        assertThat(sessoes.historico(sessao.id(), 20).orElseThrow().mensagensDesdeOReinicio())
                .filteredOn(MensagemExibida::respostaBloqueada)
                .extracting(MensagemExibida::texto)
                .containsExactly("Respondida");
    }

    /** Duas perguntas iguais no mesmo instante: só a mais recente pelo id é marcada. */
    @Test
    void perguntasRepetidasMarcamSoAUltima() {
        Sessao sessao = sessoes.salvar(Sessao.iniciar(professor, turma, versao, 40, AGORA));
        dados.mensagem(sessao.id(), "TURMA", "Oi", AGORA);
        dados.mensagem(sessao.id(), "TURMA", "Oi", AGORA);

        assertThat(sessoes.marcarRespostaBloqueada(sessao.id(), pergunta("Oi", AGORA))).isTrue();

        assertThat(jdbc.queryForList(
                        "SELECT resposta_bloqueada FROM mensagem WHERE sessao_id = ? ORDER BY id", Boolean.class, sessao.id()))
                .containsExactly(false, true);
    }

    /** Sem a pergunta na sessão, nada é marcado; a resposta da IA nunca é. */
    @Test
    void naoMarcaPerguntaQueNaoEstaNaSessao() {
        Sessao sessao = sessoes.salvar(Sessao.iniciar(professor, turma, versao, 40, AGORA));
        assertThat(sessoes.marcarRespostaBloqueada(sessao.id(), pergunta("Pergunta", AGORA))).isFalse();
        dados.mensagem(sessao.id(), "TURMA", "Pergunta", AGORA);

        assertThat(sessoes.marcarRespostaBloqueada(sessao.id(), pergunta("Outra", AGORA))).isFalse();
        assertThat(sessoes.marcarRespostaBloqueada(sessao.id(), pergunta("Pergunta", AGORA.plusSeconds(1)))).isFalse();
        assertThatThrownBy(() -> sessoes.marcarRespostaBloqueada(
                        sessao.id(), new MensagemExibida(MensagemExibida.Autoria.IA, "Pergunta", AGORA)))
                .hasRootCauseInstanceOf(IllegalArgumentException.class);
        assertThat(jdbc.queryForObject(
                        "SELECT count(*) FROM mensagem WHERE sessao_id = ? AND resposta_bloqueada", Integer.class, sessao.id()))
                .isZero();
    }

    private static MensagemExibida pergunta(String texto, Instant em) {
        return new MensagemExibida(MensagemExibida.Autoria.TURMA, texto, em);
    }

    /** Só as mais recentes voltam, mas em ordem de exibição. */
    @Test
    void historicoLimitaAsMensagensAsMaisRecentes() {
        Sessao sessao = sessoes.salvar(Sessao.iniciar(professor, turma, versao, 40, AGORA));
        for (int i = 1; i <= 5; i++) {
            dados.mensagem(sessao.id(), "TURMA", "P" + i);
        }

        HistoricoDaSessao historico = sessoes.historico(sessao.id(), 3).orElseThrow();

        assertThat(historico.mensagensDesdeOReinicio()).extracting(MensagemExibida::texto).containsExactly("P3", "P4", "P5");
        assertThat(historico.perguntasDaTurma()).isEqualTo(5);
    }
}
