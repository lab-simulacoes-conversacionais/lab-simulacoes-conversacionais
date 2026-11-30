package br.ufg.inf.labsimulacoes.cenarios.infraestrutura;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import br.ufg.inf.labsimulacoes.InfraestruturaDeTeste;
import br.ufg.inf.labsimulacoes.cenarios.dominio.Cenario;
import br.ufg.inf.labsimulacoes.cenarios.dominio.Cenarios;
import br.ufg.inf.labsimulacoes.cenarios.dominio.ConteudosDeTeste;
import br.ufg.inf.labsimulacoes.cenarios.dominio.HabilidadeBncc;
import br.ufg.inf.labsimulacoes.cenarios.dominio.Habilidades;
import br.ufg.inf.labsimulacoes.cenarios.dominio.QuestaoDoQuiz;
import br.ufg.inf.labsimulacoes.cenarios.dominio.QuizDoCenario;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

/**
 * Quiz da versão nas tabelas questao e alternativa (RF-27, RN-26), no PostgreSQL real. Cada teste desfaz o
 * que gravou; as restrições adiadas para o fim da transação são conferidas na hora com SET CONSTRAINTS.
 */
@SpringBootTest
@Import(InfraestruturaDeTeste.class)
@Transactional
class QuizNoBancoTest {

    @Autowired
    private Cenarios cenarios;

    @Autowired
    private Habilidades habilidades;

    @Autowired
    private JdbcTemplate jdbc;

    private long autor;

    @BeforeEach
    void prepararAutorECatalogo() {
        autor = jdbc.queryForObject("""
                INSERT INTO usuario (nome, email, senha_hash)
                VALUES ('Autora', 'autora-quiz@escola.test', 'hash') RETURNING id""", Long.class);
        habilidades.gravar(List.of(habilidade("EF08HI03"), habilidade("EF08HI01")));
    }

    @Test
    void quizVoltaComoFoiGravadoNaOrdemDasQuestoes() {
        Cenario salvo = cenarios.salvar(Cenario.novo(autor, ConteudosDeTeste.completo()));

        assertThat(cenarios.buscar(salvo.id()).orElseThrow().versao().conteudo().quiz())
                .isEqualTo(ConteudosDeTeste.QUIZ);
        conferirRestricoes();
    }

    @Test
    void cadaQuestaoTemQuatroAlternativasEUmaSoCorretaNoBanco() {
        Cenario salvo = cenarios.salvar(Cenario.novo(autor, ConteudosDeTeste.completo()));

        List<Map<String, Object>> linhas = jdbc.queryForList("""
                SELECT q.ordem AS questao, q.habilidade_codigo, count(a.id) AS alternativas,
                       count(a.id) FILTER (WHERE a.correta) AS corretas,
                       min(a.ordem) FILTER (WHERE a.correta) AS correta
                FROM questao q JOIN alternativa a ON a.questao_id = q.id
                WHERE q.cenario_versao_id = ?
                GROUP BY q.ordem, q.habilidade_codigo
                ORDER BY q.ordem""", salvo.versao().id());

        assertThat(linhas).hasSize(3).allSatisfy(linha -> assertThat(linha)
                .containsEntry("habilidade_codigo", "EF08HI03")
                .containsEntry("alternativas", 4L)
                .containsEntry("corretas", 1L)
                .containsEntry("correta", 1));
        assertThat(linhas).extracting(linha -> linha.get("questao")).containsExactly(1, 2, 3);
    }

    @Test
    void cenarioSemQuizVoltaComQuizVazio() {
        Cenario salvo = cenarios.salvar(Cenario.novo(autor, ConteudosDeTeste.soComTitulo()));

        assertThat(cenarios.buscar(salvo.id()).orElseThrow().versao().conteudo().quiz()).isEqualTo(QuizDoCenario.vazio());
    }

    /** O rascunho troca o quiz inteiro, e as alternativas das questões que saíram vão junto. */
    @Test
    void alterarORascunhoTrocaOQuiz() {
        Cenario salvo = cenarios.salvar(Cenario.novo(autor, ConteudosDeTeste.completo()));
        var outra = new QuestaoDoQuiz("Quando chegou a família real?", "EF08HI01",
                List.of("1808", "1822", "1889", "1500"), 0);
        var novoQuiz = new QuizDoCenario(List.of(ConteudosDeTeste.QUIZ.questoes().get(2), outra));

        cenarios.salvar(salvo.alterarRascunho(ConteudosDeTeste.completo().comQuiz(novoQuiz)));

        assertThat(cenarios.buscar(salvo.id()).orElseThrow().versao().conteudo().quiz()).isEqualTo(novoQuiz);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM alternativa a JOIN questao q ON q.id = a.questao_id
                WHERE q.cenario_versao_id = ?""", Integer.class, salvo.versao().id())).isEqualTo(8);
        conferirRestricoes();
    }

    @Test
    void versaoNovaCopiaOQuizDaAprovada() {
        long versao = cenarios.salvar(Cenario.novo(autor, ConteudosDeTeste.completo())).versao().id();
        long cenarioId = cenarioDaVersao(versao);
        aprovarPeloBanco(cenarioId, versao);

        Cenario comVersaoNova = cenarios.salvar(cenarios.buscar(cenarioId).orElseThrow().novaVersao(autor));

        assertThat(comVersaoNova.versao().numero()).isEqualTo(2);
        assertThat(cenarios.buscar(cenarioId).orElseThrow().versao().conteudo().quiz()).isEqualTo(ConteudosDeTeste.QUIZ);
    }

    /** RN-08: o quiz da versão aprovada não muda, não perde nem ganha questões. */
    @ParameterizedTest
    @ValueSource(strings = {
        "UPDATE alternativa SET texto = 'Outra' WHERE questao_id IN (SELECT id FROM questao WHERE cenario_versao_id = ?)",
        "UPDATE questao SET enunciado = 'Outro' WHERE cenario_versao_id = ?",
        "DELETE FROM alternativa WHERE questao_id IN (SELECT id FROM questao WHERE cenario_versao_id = ?)",
        "DELETE FROM questao WHERE cenario_versao_id = ?",
        "INSERT INTO questao (cenario_versao_id, ordem, enunciado, habilidade_codigo) VALUES (?, 4, 'Nova?', 'EF08HI03')"
    })
    void quizDaVersaoAprovadaEImutavel(String alteracao) {
        long versao = cenarios.salvar(Cenario.novo(autor, ConteudosDeTeste.completo())).versao().id();
        aprovarPeloBanco(cenarioDaVersao(versao), versao);

        assertThatThrownBy(() -> jdbc.update(alteracao, versao))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("imutável");
    }

    /** RN-26: o banco não aceita questão sem as quatro alternativas, conferidas no fim da transação. */
    @Test
    void questaoComMenosDeQuatroAlternativasERecusada() {
        long versao = versaoEmRascunho();
        long questao = inserirQuestao(versao, 1);
        inserirAlternativa(questao, 1, true);
        inserirAlternativa(questao, 2, false);
        inserirAlternativa(questao, 3, false);

        assertThatThrownBy(this::conferirRestricoes)
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("4 alternativas e uma correta");
    }

    @Test
    void questaoSemAlternativaCorretaERecusada() {
        long versao = versaoEmRascunho();
        long questao = inserirQuestao(versao, 1);
        for (int ordem = 1; ordem <= 4; ordem++) {
            inserirAlternativa(questao, ordem, false);
        }

        assertThatThrownBy(this::conferirRestricoes)
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("4 alternativas e uma correta");
    }

    @Test
    void tirarUmaAlternativaDeQuestaoCompletaERecusado() {
        long versao = cenarios.salvar(Cenario.novo(autor, ConteudosDeTeste.completo())).versao().id();
        conferirRestricoes();

        jdbc.update("DELETE FROM alternativa WHERE ordem = 4 AND questao_id IN "
                + "(SELECT id FROM questao WHERE cenario_versao_id = ? AND ordem = 1)", versao);

        assertThatThrownBy(this::conferirRestricoes).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void duasCorretasNaMesmaQuestaoSaoRecusadas() {
        long questao = inserirQuestao(versaoEmRascunho(), 1);
        inserirAlternativa(questao, 1, true);

        assertThatThrownBy(() -> inserirAlternativa(questao, 2, true))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void quintaAlternativaERecusada() {
        long questao = inserirQuestao(versaoEmRascunho(), 1);

        assertThatThrownBy(() -> inserirAlternativa(questao, 5, false))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void decimaPrimeiraQuestaoERecusada() {
        long versao = versaoEmRascunho();

        assertThatThrownBy(() -> inserirQuestao(versao, 11)).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void duasQuestoesNaMesmaPosicaoSaoRecusadas() {
        long versao = versaoEmRascunho();
        inserirQuestao(versao, 1);

        assertThatThrownBy(() -> inserirQuestao(versao, 1)).isInstanceOf(DataIntegrityViolationException.class);
    }

    /** Cada questão fica ligada a uma habilidade que existe no catálogo da BNCC. */
    @Test
    void questaoComHabilidadeForaDoCatalogoERecusada() {
        long versao = versaoEmRascunho();

        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO questao (cenario_versao_id, ordem, enunciado, habilidade_codigo)
                VALUES (?, 1, 'Pergunta?', 'EF09HI99')""", versao))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    private long versaoEmRascunho() {
        return cenarios.salvar(Cenario.novo(autor, ConteudosDeTeste.soComTitulo())).versao().id();
    }

    private long inserirQuestao(long versao, int ordem) {
        return jdbc.queryForObject("""
                INSERT INTO questao (cenario_versao_id, ordem, enunciado, habilidade_codigo)
                VALUES (?, ?, 'Pergunta?', 'EF08HI03') RETURNING id""", Long.class, versao, ordem);
    }

    private void inserirAlternativa(long questao, int ordem, boolean correta) {
        jdbc.update("INSERT INTO alternativa (questao_id, ordem, texto, correta) VALUES (?, ?, ?, ?)",
                questao, ordem, "Alternativa " + ordem, correta);
    }

    /** Aplica agora as restrições adiadas, como o COMMIT faria. */
    private void conferirRestricoes() {
        jdbc.execute("SET CONSTRAINTS ALL IMMEDIATE");
        jdbc.execute("SET CONSTRAINTS ALL DEFERRED");
    }

    private long cenarioDaVersao(long versao) {
        return jdbc.queryForObject("SELECT cenario_id FROM cenario_versao WHERE id = ?", Long.class, versao);
    }

    /** Aprova sem passar pela curadoria, que tem os seus próprios testes: aqui só importa a versão aprovada. */
    private void aprovarPeloBanco(long cenario, long versao) {
        long curadora = jdbc.queryForObject("""
                INSERT INTO usuario (nome, email, senha_hash)
                VALUES ('Curadora', 'curadora-quiz@escola.test', 'hash') RETURNING id""", Long.class);
        jdbc.update("""
                UPDATE cenario_versao SET status = 'APROVADA', aprovado_por_id = ?, aprovado_em = now()
                WHERE id = ?""", curadora, versao);
        jdbc.update("UPDATE cenario SET status = 'APROVADO', versao_vigente_id = ? WHERE id = ?", versao, cenario);
    }

    private static HabilidadeBncc habilidade(String codigo) {
        return new HabilidadeBncc(codigo, "Descrição", "EF", List.of(8), "História");
    }
}
