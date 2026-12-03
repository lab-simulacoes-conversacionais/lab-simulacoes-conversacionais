package br.ufg.inf.labsimulacoes.sessoes.infraestrutura;

import br.ufg.inf.labsimulacoes.sessoes.dominio.RespostasDaQuestao;
import br.ufg.inf.labsimulacoes.sessoes.dominio.ResultadoDoQuiz;
import br.ufg.inf.labsimulacoes.sessoes.dominio.ResultadosDoQuiz;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Resultado do quiz em sessao.presentes e resultado_quiz (RF-28). A questão chega pela posição no quiz da
 * versão, a partir de 1, e a alternativa pela posição na questão; o quiz da versão aprovada não muda (RN-08).
 *
 * <p>A posição da questão é contada em ordem da coluna ordem, como a {@code VersaoAprovada} numera o quiz,
 * e não é a própria coluna: assim a projeção e o registro falam da mesma questão mesmo se a ordem gravada
 * tiver um buraco.
 */
@Repository
class ResultadosDoQuizJdbc implements ResultadosDoQuiz {

    /** As questões de uma versão com a posição de cada uma, a partir de 1. */
    private static final String QUESTOES_NUMERADAS =
            "SELECT id, row_number() OVER (ORDER BY ordem) AS numero FROM questao WHERE cenario_versao_id = ";

    private static final String INSERIR = "INSERT INTO resultado_quiz (sessao_id, alternativa_id, quantidade, registrado_em)\n"
            + "SELECT ?, a.id, ?, ?\n"
            + "FROM (" + QUESTOES_NUMERADAS + "?) q\n"
            + "JOIN alternativa a ON a.questao_id = q.id\n"
            + "WHERE q.numero = ? AND a.ordem = ?";

    /** Os presentes vêm na mesma consulta das contagens, para uma correção no meio não misturar os dois. */
    private static final String CONTAGENS = "SELECT s.presentes, q.numero AS questao, a.ordem AS alternativa, r.quantidade\n"
            + "FROM sessao s\n"
            + "JOIN LATERAL (" + QUESTOES_NUMERADAS + "s.cenario_versao_id) q ON true\n"
            + "JOIN alternativa a ON a.questao_id = q.id\n"
            + "JOIN resultado_quiz r ON r.alternativa_id = a.id AND r.sessao_id = s.id\n"
            + "WHERE s.id = ?\n"
            + "ORDER BY q.numero, a.ordem";

    private final JdbcTemplate jdbc;

    ResultadosDoQuizJdbc(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Quem chama abre a transação: os presentes e as contagens são gravados juntos. */
    @Override
    public void registrar(long sessaoId, long versaoId, ResultadoDoQuiz resultado, Instant em) {
        // As contagens antigas saem antes: o trigger do RN-27 não deixa os presentes baixarem com elas gravadas.
        jdbc.update("DELETE FROM resultado_quiz WHERE sessao_id = ?", sessaoId);
        jdbc.update("UPDATE sessao SET presentes = ? WHERE id = ?", resultado.presentes(), sessaoId);
        OffsetDateTime registradoEm = em.atOffset(ZoneOffset.UTC);
        List<Object[]> linhas = new ArrayList<>();
        for (RespostasDaQuestao respostas : resultado.questoes()) {
            for (int posicao = 0; posicao < RespostasDaQuestao.NUMERO_DE_ALTERNATIVAS; posicao++) {
                linhas.add(new Object[] {
                    sessaoId, respostas.porAlternativa().get(posicao), registradoEm, versaoId, respostas.questao(),
                    posicao + 1
                });
            }
        }
        int[] gravadas = jdbc.batchUpdate(INSERIR, linhas);
        if (Arrays.stream(gravadas).anyMatch(gravada -> gravada != 1)) {
            throw new IllegalStateException(
                    "O quiz da versão " + versaoId + " não tem todas as questões e alternativas informadas");
        }
    }

    /** Todas as contagens de um registro são gravadas com o mesmo momento. */
    @Override
    public Optional<Instant> registradoEm(long sessaoId) {
        OffsetDateTime registradoEm = jdbc.queryForObject(
                "SELECT max(registrado_em) FROM resultado_quiz WHERE sessao_id = ?", OffsetDateTime.class, sessaoId);
        return Optional.ofNullable(registradoEm).map(OffsetDateTime::toInstant);
    }

    @Override
    public Optional<ResultadoDoQuiz> buscar(long sessaoId) {
        Map<Integer, Integer[]> porQuestao = new TreeMap<>();
        int[] presentes = new int[1];
        jdbc.query(CONTAGENS, linha -> {
            presentes[0] = linha.getInt("presentes");
            Integer[] contagens = porQuestao.computeIfAbsent(
                    linha.getInt("questao"), questao -> new Integer[RespostasDaQuestao.NUMERO_DE_ALTERNATIVAS]);
            contagens[linha.getInt("alternativa") - 1] = linha.getInt("quantidade");
        }, sessaoId);
        if (porQuestao.isEmpty()) {
            return Optional.empty();
        }
        List<RespostasDaQuestao> questoes = porQuestao.entrySet().stream()
                .map(questao -> new RespostasDaQuestao(questao.getKey(), Arrays.asList(questao.getValue())))
                .toList();
        return Optional.of(new ResultadoDoQuiz(presentes[0], questoes));
    }
}
