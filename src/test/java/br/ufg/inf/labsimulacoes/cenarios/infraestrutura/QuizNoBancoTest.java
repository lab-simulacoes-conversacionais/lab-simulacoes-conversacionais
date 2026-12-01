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

    // Quiz sugerido pela IA (RF-27, RN-04)

    @Test
    void quizSugeridoVoltaMarcadoComOsMetadadosDaGeracao() {
        long geracao = inserirGeracao();
        Cenario salvo = cenarios.salvar(comQuizSugerido(geracao));

        QuizDoCenario lido = cenarios.buscar(salvo.id()).orElseThrow().versao().conteudo().quiz();

        assertThat(lido.sugeridoPorIa()).isTrue();
        assertThat(lido.sugestaoDaIa()).isEqualTo(geracao);
        assertThat(lido.questoes()).isEqualTo(ConteudosDeTeste.QUIZ.questoes());
        conferirRestricoes();
    }

    @Test
    void quizDoAutorNaoTemLinhaDeMarca() {
        Cenario salvo = cenarios.salvar(Cenario.novo(autor, ConteudosDeTeste.completo()));

        assertThat(cenarios.buscar(salvo.id()).orElseThrow().versao().conteudo().quiz().sugeridoPorIa()).isFalse();
        assertThat(marcas(salvo.versao().id())).isZero();
    }

    /** O formulário manda o quiz sem a marca; o domínio a mantém, e o rascunho regravado continua marcado. */
    @Test
    void salvarORascunhoDeNovoMantemAMarca() {
        long geracao = inserirGeracao();
        Cenario salvo = cenarios.salvar(comQuizSugerido(geracao));

        cenarios.salvar(salvo.alterarRascunho(ConteudosDeTeste.completo()));

        assertThat(cenarios.buscar(salvo.id()).orElseThrow().versao().conteudo().quiz().sugestaoDaIa())
                .isEqualTo(geracao);
        assertThat(marcas(salvo.versao().id())).isEqualTo(1);
    }

    @Test
    void quizApagadoNoRascunhoApagaAMarca() {
        Cenario salvo = cenarios.salvar(comQuizSugerido(inserirGeracao()));

        cenarios.salvar(salvo.alterarRascunho(ConteudosDeTeste.completo().comQuiz(QuizDoCenario.vazio())));

        assertThat(cenarios.buscar(salvo.id()).orElseThrow().versao().conteudo().quiz()).isEqualTo(QuizDoCenario.vazio());
        assertThat(marcas(salvo.versao().id())).isZero();
    }

    @Test
    void versaoNovaCopiaAMarcaDoQuiz() {
        long geracao = inserirGeracao();
        long versao = cenarios.salvar(comQuizSugerido(geracao)).versao().id();
        long cenarioId = cenarioDaVersao(versao);
        aprovarPeloBanco(cenarioId, versao);

        Cenario comVersaoNova = cenarios.salvar(cenarios.buscar(cenarioId).orElseThrow().novaVersao(autor));

        assertThat(marcas(comVersaoNova.versao().id())).isEqualTo(1);
        assertThat(cenarios.buscar(cenarioId).orElseThrow().versao().conteudo().quiz().sugestaoDaIa())
                .isEqualTo(geracao);
    }

    /** RN-08: a marca do quiz aprovado não sai nem entra. */
    @ParameterizedTest
    @ValueSource(strings = {
        "DELETE FROM quiz_sugerido_por_ia WHERE cenario_versao_id = ?",
        "UPDATE quiz_sugerido_por_ia SET cenario_versao_id = cenario_versao_id WHERE cenario_versao_id = ?"
    })
    void marcaDoQuizAprovadoEImutavel(String alteracao) {
        long versao = cenarios.salvar(comQuizSugerido(inserirGeracao())).versao().id();
        aprovarPeloBanco(cenarioDaVersao(versao), versao);

        assertThatThrownBy(() -> jdbc.update(alteracao, versao))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("imutável");
    }

    @Test
    void quizAprovadoNaoGanhaAMarca() {
        long versao = cenarios.salvar(Cenario.novo(autor, ConteudosDeTeste.completo())).versao().id();
        aprovarPeloBanco(cenarioDaVersao(versao), versao);

        assertThatThrownBy(() -> jdbc.update(
                        "INSERT INTO quiz_sugerido_por_ia (cenario_versao_id) VALUES (?)", versao))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("imutável");
    }

    /** RNF-10: a retenção apaga os metadados da geração, mesmo de versão aprovada, e a marca continua. */
    @Test
    void apagarOsMetadadosDaGeracaoMantemAMarcaDoQuizAprovado() {
        long geracao = inserirGeracao();
        Cenario salvo = cenarios.salvar(comQuizSugerido(geracao));
        aprovarPeloBanco(salvo.id(), salvo.versao().id());

        jdbc.update("DELETE FROM resposta_ia_meta WHERE id = ?", geracao);

        QuizDoCenario lido = cenarios.buscar(salvo.id()).orElseThrow().versao().conteudo().quiz();
        assertThat(lido.sugeridoPorIa()).isTrue();
        assertThat(lido.sugestaoDaIa()).isNull();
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

    private Cenario comQuizSugerido(long geracao) {
        var quiz = new QuizDoCenario(ConteudosDeTeste.QUIZ.questoes(), true, geracao);
        return Cenario.novo(autor, ConteudosDeTeste.completo().comQuiz(quiz));
    }

    private long inserirGeracao() {
        return jdbc.queryForObject("""
                INSERT INTO resposta_ia_meta (provedor, modelo, versao_prompt)
                VALUES ('openai', 'modelo', 'quiz-v1') RETURNING id""", Long.class);
    }

    private int marcas(long versao) {
        return jdbc.queryForObject(
                "SELECT count(*) FROM quiz_sugerido_por_ia WHERE cenario_versao_id = ?", Integer.class, versao);
    }

    private static HabilidadeBncc habilidade(String codigo) {
        return new HabilidadeBncc(codigo, "Descrição", "EF", List.of(8), "História");
    }
}
