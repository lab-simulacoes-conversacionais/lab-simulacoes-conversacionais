package br.ufg.inf.labsimulacoes.metricas.dominio;

/** Porta de persistência dos resultados do quiz que as métricas medem (RF-31). */
public interface QuizzesMedidos {

    /**
     * Grava o resultado do quiz da sessão, por upsert na chave da sessão. Diferente dos contadores da sessão
     * ({@link SessoesMedidas}), o resultado não só cresce: o professor corrige uma contagem registrando de novo, e a
     * correção pode diminuir qualquer número. O registro mais novo substitui o anterior inteiro; um mais velho que o
     * gravado é ignorado, e a reentrega do mesmo registro deixa a linha igual.
     *
     * @return {@code true} se a linha mudou
     */
    boolean gravar(RegistroDoQuiz registro);
}
