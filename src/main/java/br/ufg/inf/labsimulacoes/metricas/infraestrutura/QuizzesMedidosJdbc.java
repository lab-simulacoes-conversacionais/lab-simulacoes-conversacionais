package br.ufg.inf.labsimulacoes.metricas.infraestrutura;

import br.ufg.inf.labsimulacoes.metricas.dominio.QuizDaSessao;
import br.ufg.inf.labsimulacoes.metricas.dominio.QuizzesMedidos;
import br.ufg.inf.labsimulacoes.metricas.dominio.RegistroDoQuiz;
import java.time.ZoneOffset;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Tabela metrica_quiz, com a sessão como chave e sem ligação com metrica_sessao: o quiz pode chegar antes do
 * encerramento.
 *
 * <p>A regra é diferente da dos contadores ({@code SessoesMedidasJdbc}). Lá os contadores só crescem, então no mesmo
 * instante vale o retrato que não diminui nenhum, e um nulo não apaga número. Aqui a correção pode diminuir qualquer
 * número, e por isso só o momento decide: o registro mais novo substitui o anterior inteiro, mesmo menor; o mais
 * velho é ignorado; o do mesmo instante, que é a reentrega do mesmo registro, deixa a linha igual. Sessões garante
 * que cada registro da mesma sessão venha depois do anterior.
 */
@Repository
class QuizzesMedidosJdbc implements QuizzesMedidos {

    private static final String GRAVAR = """
            INSERT INTO metrica_quiz AS m (sessao_id, presentes, questoes, respostas, acertos, registrado_em)
            VALUES (?, ?, ?, ?, ?, ?)
            ON CONFLICT (sessao_id) DO UPDATE SET
                presentes     = EXCLUDED.presentes,
                questoes      = EXCLUDED.questoes,
                respostas     = EXCLUDED.respostas,
                acertos       = EXCLUDED.acertos,
                registrado_em = EXCLUDED.registrado_em
            WHERE EXCLUDED.registrado_em > m.registrado_em""";

    private final JdbcTemplate jdbc;

    QuizzesMedidosJdbc(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public boolean gravar(RegistroDoQuiz registro) {
        QuizDaSessao quiz = registro.quiz();
        return jdbc.update(
                        GRAVAR,
                        registro.sessaoId(),
                        quiz.presentes(),
                        quiz.questoes(),
                        quiz.respostas(),
                        quiz.acertos(),
                        registro.registradoEm().atOffset(ZoneOffset.UTC))
                == 1;
    }
}
