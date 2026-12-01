package br.ufg.inf.labsimulacoes.cenarios.infraestrutura;

import br.ufg.inf.labsimulacoes.cenarios.dominio.QuestaoDoQuiz;
import br.ufg.inf.labsimulacoes.cenarios.dominio.QuizDoCenario;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.stream.IntStream;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Tabelas questao e alternativa: o quiz de uma versão do cenário (RF-27, RN-26). O quiz é parte da versão
 * e só é gravado por {@link CenariosJdbc}, na mesma transação da versão.
 *
 * <p>A posição da questão e a da alternativa ficam na coluna ordem, a partir de 1, e a correta é marcada
 * na própria alternativa.
 */
@Component
class QuizDaVersaoJdbc {

    /**
     * O quiz da versão de alias {@code v}, como JSON na coluna quiz: lido na mesma consulta da versão, sem
     * uma ida ao banco por versão nas listas.
     */
    static final String COLUNA_DO_QUIZ = """
            (SELECT COALESCE(jsonb_agg(jsonb_build_object(
                        'enunciado', q.enunciado,
                        'habilidade', q.habilidade_codigo,
                        'alternativas', (SELECT jsonb_agg(a.texto ORDER BY a.ordem)
                                         FROM alternativa a WHERE a.questao_id = q.id),
                        'correta', (SELECT a.ordem - 1 FROM alternativa a
                                    WHERE a.questao_id = q.id AND a.correta))
                    ORDER BY q.ordem), '[]'::jsonb)
             FROM questao q WHERE q.cenario_versao_id = v.id)::text AS quiz""";

    private static final TypeReference<List<QuestaoJson>> QUESTOES = new TypeReference<>() {};

    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    QuizDaVersaoJdbc(JdbcTemplate jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    /** Só para versões que ainda não foram aprovadas: o banco recusa mexer no quiz aprovado (RN-08). */
    void gravar(long versaoId, QuizDoCenario quiz) {
        List<QuestaoDoQuiz> questoes = quiz.questoes();
        for (int posicao = 0; posicao < questoes.size(); posicao++) {
            gravarQuestao(versaoId, posicao + 1, questoes.get(posicao));
        }
    }

    /** O rascunho troca o quiz inteiro, como as habilidades: as alternativas saem junto com as questões. */
    void substituir(long versaoId, QuizDoCenario quiz) {
        jdbc.update("DELETE FROM questao WHERE cenario_versao_id = ?", versaoId);
        gravar(versaoId, quiz);
    }

    /** @param coluna o valor da coluna de {@link #COLUNA_DO_QUIZ} */
    QuizDoCenario deJson(String coluna) {
        try {
            return new QuizDoCenario(json.readValue(coluna, QUESTOES).stream().map(QuestaoJson::paraDominio).toList());
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Quiz do cenário com JSON inválido", e);
        }
    }

    private void gravarQuestao(long versaoId, int ordem, QuestaoDoQuiz questao) {
        Long questaoId = jdbc.queryForObject("""
                INSERT INTO questao (cenario_versao_id, ordem, enunciado, habilidade_codigo)
                VALUES (?, ?, ?, ?) RETURNING id""",
                Long.class,
                versaoId,
                ordem,
                questao.enunciado(),
                questao.habilidade());
        List<Object[]> alternativas = IntStream.range(0, QuestaoDoQuiz.NUMERO_DE_ALTERNATIVAS)
                .mapToObj(posicao -> new Object[] {
                    questaoId, posicao + 1, questao.alternativas().get(posicao), posicao == questao.correta()
                })
                .toList();
        jdbc.batchUpdate(
                "INSERT INTO alternativa (questao_id, ordem, texto, correta) VALUES (?, ?, ?, ?)", alternativas);
    }

    /** Formato montado por {@link #COLUNA_DO_QUIZ}. */
    record QuestaoJson(String enunciado, String habilidade, List<String> alternativas, int correta) {

        QuestaoDoQuiz paraDominio() {
            return new QuestaoDoQuiz(enunciado, habilidade, alternativas, correta);
        }
    }
}
