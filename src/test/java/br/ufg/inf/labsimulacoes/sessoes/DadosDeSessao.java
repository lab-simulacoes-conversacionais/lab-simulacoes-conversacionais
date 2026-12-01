package br.ufg.inf.labsimulacoes.sessoes;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Monta direto no banco o que uma sessão precisa: usuários, turma e uma versão de cenário aprovada.
 * Assim os testes de Sessões não dependem dos casos de uso internos de Cenários e Acesso.
 *
 * <p>Os nomes levam um sufixo aleatório, para os testes que confirmam a transação não colidirem.
 */
public final class DadosDeSessao {

    /** No formato do JSONB de cenario_versao.conteudo; as perguntas disparadoras entram no {@code %s}. */
    private static final String ROTEIRO_COMPLETO = """
            {"personagem": "Santos Dumont", "papelDaIa": "Contar a história do voo do 14-bis",
             "contexto": "Paris, 1906", "objetivos": ["Compreender a invenção do avião"],
             "limitesDeAssunto": ["Política atual"], "fontes": ["Museu Aeroespacial"],
             "perguntasDisparadoras": [%s]}""";

    private final JdbcTemplate jdbc;

    public DadosDeSessao(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Usuário com os perfis dados; devolve o e-mail, que é o nome do login nos testes. */
    public String usuario(String... perfis) {
        String email = UUID.randomUUID() + "@escola.test";
        long id = jdbc.queryForObject(
                "INSERT INTO usuario (nome, email, senha_hash) VALUES ('Nome', ?, 'hash') RETURNING id", Long.class, email);
        for (String perfil : perfis) {
            jdbc.update("INSERT INTO usuario_perfil (usuario_id, perfil) VALUES (?, ?)", id, perfil);
        }
        return email;
    }

    public long idDe(String email) {
        return jdbc.queryForObject("SELECT id FROM usuario WHERE email = ?", Long.class, email);
    }

    public long turma() {
        return jdbc.queryForObject(
                "INSERT INTO turma (escola, ano_serie, turno, rotulo) VALUES ('Escola', '8º ano', 'Manhã', ?) RETURNING id",
                Long.class,
                "8º " + UUID.randomUUID());
    }

    /**
     * Cenário Aprovado com versão vigente, como a curadoria deixa (RN-01, RN-08): com todos os campos que
     * o envio à curadoria exige (RN-02, RN-03), que o prompt do personagem usa.
     */
    public VersaoNoBanco cenarioAprovado(long autorId, long curadorId) {
        return cenarioAprovado(autorId, curadorId, List.of());
    }

    /** Como o {@link #cenarioAprovado(long, long)}, com as perguntas disparadoras dadas (RF-18). */
    public VersaoNoBanco cenarioAprovado(long autorId, long curadorId, List<String> perguntasDisparadoras) {
        long cenarioId = cenario(autorId, "APROVADO");
        long versaoId = jdbc.queryForObject(
                """
                INSERT INTO cenario_versao (cenario_id, numero, status, titulo, conteudo, componente, etapa, ano,
                                            faixa_etaria, duracao_prevista_min, criado_por_id, aprovado_por_id,
                                            aprovado_em)
                VALUES (?, 1, 'APROVADA', 'O voo do 14-bis', ?::jsonb, 'História', 'EF', '8', '13 a 14 anos', 20,
                        ?, ?, now()) RETURNING id""",
                Long.class,
                cenarioId,
                ROTEIRO_COMPLETO.formatted(jsonDe(perguntasDisparadoras)),
                autorId,
                curadorId);
        jdbc.update("""
                INSERT INTO habilidade_bncc (codigo, descricao, etapa, ano, componente)
                VALUES ('EF08HI03', 'Descrição', 'EF', '8', 'História') ON CONFLICT DO NOTHING""");
        jdbc.update("INSERT INTO versao_habilidade (cenario_versao_id, habilidade_codigo) VALUES (?, 'EF08HI03')", versaoId);
        jdbc.update("UPDATE cenario SET versao_vigente_id = ? WHERE id = ?", versaoId, cenarioId);
        return new VersaoNoBanco(cenarioId, versaoId);
    }

    /**
     * Cenário Aprovado cuja versão vigente tem um quiz de três questões ligadas à habilidade da versão
     * (RN-26). O quiz entra com a versão em rascunho, porque o da versão aprovada não muda (RN-08), e só
     * depois ela é aprovada. Em cada questão, a primeira alternativa é a correta.
     */
    public VersaoNoBanco cenarioAprovadoComQuiz(long autorId, long curadorId) {
        return cenarioAprovadoComQuiz(autorId, curadorId, 1, 2, 3);
    }

    /**
     * Como o {@link #cenarioAprovadoComQuiz(long, long)}, com as questões gravadas nas posições dadas da
     * coluna ordem, que podem ter buraco. O enunciado é "Questão " e a ordem gravada.
     */
    public VersaoNoBanco cenarioAprovadoComQuiz(long autorId, long curadorId, int... ordens) {
        long cenarioId = cenario(autorId, "APROVADO");
        long versaoId = jdbc.queryForObject(
                """
                INSERT INTO cenario_versao (cenario_id, numero, status, titulo, conteudo, componente, etapa, ano,
                                            faixa_etaria, duracao_prevista_min, criado_por_id)
                VALUES (?, 1, 'RASCUNHO', 'O voo do 14-bis', ?::jsonb, 'História', 'EF', '8', '13 a 14 anos', 20, ?)
                RETURNING id""",
                Long.class,
                cenarioId,
                ROTEIRO_COMPLETO.formatted(""),
                autorId);
        jdbc.update("""
                INSERT INTO habilidade_bncc (codigo, descricao, etapa, ano, componente)
                VALUES ('EF08HI03', 'Descrição', 'EF', '8', 'História') ON CONFLICT DO NOTHING""");
        jdbc.update("INSERT INTO versao_habilidade (cenario_versao_id, habilidade_codigo) VALUES (?, 'EF08HI03')", versaoId);
        // Um comando por questão, com as alternativas: o banco confere as quatro e a correta no fim da transação.
        for (int questao : ordens) {
            jdbc.update(
                    """
                    WITH nova AS (
                        INSERT INTO questao (cenario_versao_id, ordem, enunciado, habilidade_codigo)
                        VALUES (?, ?, ?, 'EF08HI03') RETURNING id)
                    INSERT INTO alternativa (questao_id, ordem, texto, correta)
                    SELECT nova.id, posicao, 'Alternativa ' || posicao, posicao = 1
                    FROM nova, generate_series(1, 4) AS posicao""",
                    versaoId,
                    questao,
                    "Questão " + questao + "?");
        }
        jdbc.update(
                "UPDATE cenario_versao SET status = 'APROVADA', aprovado_por_id = ?, aprovado_em = now() WHERE id = ?",
                curadorId,
                versaoId);
        jdbc.update("UPDATE cenario SET versao_vigente_id = ? WHERE id = ?", versaoId, cenarioId);
        return new VersaoNoBanco(cenarioId, versaoId);
    }

    /** Cenário ainda em rascunho, que não pode ir para a sala (RN-01). */
    public long cenarioEmRascunho(long autorId) {
        long cenarioId = cenario(autorId, "RASCUNHO");
        jdbc.update(
                """
                INSERT INTO cenario_versao (cenario_id, numero, status, titulo, conteudo, criado_por_id)
                VALUES (?, 1, 'RASCUNHO', 'Rascunho', '{}'::jsonb, ?)""",
                cenarioId,
                autorId);
        return cenarioId;
    }

    /**
     * Pergunta da turma ou resposta da IA gravada agora, pelo relógio da aplicação, como o RF-16 grava.
     * O corte do reinício compara com o horário do reinício, que também vem da aplicação; com o relógio
     * do banco, um container adiantado deixava a mensagem depois de um reinício feito em seguida.
     */
    public void mensagem(long sessaoId, String autoria, String texto) {
        mensagem(sessaoId, autoria, texto, Instant.now().truncatedTo(ChronoUnit.MICROS));
    }

    public void mensagem(long sessaoId, String autoria, String texto, Instant em) {
        jdbc.update(
                "INSERT INTO mensagem (sessao_id, autoria, texto, criado_em) VALUES (?, ?, ?, ?)",
                sessaoId,
                autoria,
                texto,
                em.atOffset(ZoneOffset.UTC));
    }

    /** Os textos como itens de um array JSON, com aspas e barras escapadas. */
    private static String jsonDe(List<String> textos) {
        return textos.stream()
                .map(texto -> '"' + texto.replace("\\", "\\\\").replace("\"", "\\\"") + '"')
                .collect(Collectors.joining(", "));
    }

    private long cenario(long autorId, String status) {
        return jdbc.queryForObject(
                "INSERT INTO cenario (autor_id, status) VALUES (?, ?) RETURNING id", Long.class, autorId, status);
    }

    public record VersaoNoBanco(long cenarioId, long versaoId) {}
}
