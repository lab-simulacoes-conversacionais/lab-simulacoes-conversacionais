package br.ufg.inf.labsimulacoes.cenarios.dominio;

import java.time.Duration;

/** Porta da contagem de perguntas ao personagem por usuário (RN-38). A implementação fica na infraestrutura. */
public interface PerguntasAoPersonagem {

    /**
     * Conta mais uma pergunta do usuário na janela atual. A janela começa na primeira pergunta e, quando
     * acaba, a contagem volta a zero.
     *
     * @return as perguntas do usuário na janela atual, contando esta, e quanto falta para ela acabar
     */
    ContagemNaJanela registrar(long usuarioId, Duration janela);
}
