package br.ufg.inf.labsimulacoes.cenarios.dominio;

import java.util.List;
import java.util.stream.Stream;

/**
 * O que o autor informa em uma versão do cenário (RF-06).
 *
 * <p>O rascunho pode estar incompleto, mas precisa de título para ser identificado na lista. A
 * duração, quando informada, fica sempre entre 10 e 30 minutos (RN-17).
 *
 * @param duracaoPrevistaMin em minutos
 * @param quiz aplicado depois da simulação (RF-27); vazio enquanto o autor não o cadastrou
 */
public record ConteudoDoCenario(
        String titulo,
        RoteiroDoCenario roteiro,
        VinculoCurricular curriculo,
        String faixaEtaria,
        Integer duracaoPrevistaMin,
        QuizDoCenario quiz) {

    public static final int DURACAO_MINIMA_MIN = 10;
    public static final int DURACAO_MAXIMA_MIN = 30;

    public ConteudoDoCenario {
        titulo = Textos.opcional(titulo);
        if (titulo == null) {
            throw new IllegalArgumentException("O título do cenário é obrigatório");
        }
        roteiro = roteiro == null ? RoteiroDoCenario.vazio() : roteiro;
        curriculo = curriculo == null ? VinculoCurricular.vazio() : curriculo;
        faixaEtaria = Textos.opcional(faixaEtaria);
        if (duracaoPrevistaMin != null
                && (duracaoPrevistaMin < DURACAO_MINIMA_MIN || duracaoPrevistaMin > DURACAO_MAXIMA_MIN)) {
            throw new IllegalArgumentException("A duração prevista precisa estar entre "
                    + DURACAO_MINIMA_MIN + " e " + DURACAO_MAXIMA_MIN + " minutos");
        }
        quiz = quiz == null ? QuizDoCenario.vazio() : quiz;
    }

    /** Conteúdo ainda sem quiz, como o dos cenários aprovados antes da E4 (RN-26). */
    public ConteudoDoCenario(
            String titulo,
            RoteiroDoCenario roteiro,
            VinculoCurricular curriculo,
            String faixaEtaria,
            Integer duracaoPrevistaMin) {
        this(titulo, roteiro, curriculo, faixaEtaria, duracaoPrevistaMin, null);
    }

    public ConteudoDoCenario comQuiz(QuizDoCenario novo) {
        return new ConteudoDoCenario(titulo, roteiro, curriculo, faixaEtaria, duracaoPrevistaMin, novo);
    }

    /**
     * Todas as habilidades da BNCC citadas: as do vínculo curricular e as que o quiz avalia. É o que
     * precisa existir no catálogo para o conteúdo ser gravado (RF-05).
     */
    public List<String> habilidadesCitadas() {
        return Stream.concat(curriculo.habilidades().stream(), quiz.habilidades().stream()).distinct().toList();
    }

    /** O que ainda falta para ir à curadoria (RN-02, RN-03, RN-26). Vazio quando o conteúdo está completo. */
    public List<PendenciaDoCenario> pendencias() {
        return pendencias(ExigenciaDoQuiz.OBRIGATORIO);
    }

    /** Como {@link #pendencias()}, com as do quiz só se ele for exigido. */
    public List<PendenciaDoCenario> pendencias(ExigenciaDoQuiz exigencia) {
        return exigencia.aplicar(PendenciaDoCenario.de(this));
    }
}
