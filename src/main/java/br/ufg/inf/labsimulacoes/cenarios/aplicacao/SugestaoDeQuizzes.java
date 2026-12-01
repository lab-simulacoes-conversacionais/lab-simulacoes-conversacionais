package br.ufg.inf.labsimulacoes.cenarios.aplicacao;

import br.ufg.inf.labsimulacoes.acesso.UsuarioLogado;
import br.ufg.inf.labsimulacoes.cenarios.dominio.Cenario;
import br.ufg.inf.labsimulacoes.cenarios.dominio.CenarioNaoEncontrado;
import br.ufg.inf.labsimulacoes.cenarios.dominio.Cenarios;
import br.ufg.inf.labsimulacoes.cenarios.dominio.LimiteDeSugestoes;
import br.ufg.inf.labsimulacoes.cenarios.dominio.PedidosDeSugestao;
import br.ufg.inf.labsimulacoes.cenarios.dominio.QuizDoCenario;
import br.ufg.inf.labsimulacoes.ia.AdaptadorDeIa;
import br.ufg.inf.labsimulacoes.ia.BloqueioDeDadosPessoais;
import br.ufg.inf.labsimulacoes.ia.PedidoDeQuiz;
import br.ufg.inf.labsimulacoes.ia.SugestaoDeQuiz;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Sugestão do quiz de um rascunho pela IA (RF-27). O autor pede, a IA propõe questões ligadas aos objetivos
 * e às habilidades BNCC do rascunho, e as que estiverem no formato do RN-26 entram no rascunho, com o quiz
 * marcado para o curador conferir os fatos (RN-04). Daí o autor revisa e envia à curadoria como sempre.
 *
 * <p>Só vale para o rascunho sem quiz: a sugestão nunca substitui o que o autor escreveu, nem mexe em
 * versão em curadoria ou aprovada. Tudo isso é conferido antes de chamar a IA, para um pedido recusado não
 * gastar tokens, e de novo na gravação, que relê o rascunho: ele pode ter mudado durante a geração.
 *
 * <p>O pedido conta no mesmo limite da sugestão de cenário (RNF-13). A geração leva segundos e fica fora
 * de transação; só a gravação tem a sua.
 */
@Service
@PreAuthorize("hasAnyRole('PROFESSOR', 'CURADOR')")
public class SugestaoDeQuizzes {

    private final AdaptadorDeIa adaptador;
    private final Cenarios cenarios;
    private final UsuarioLogado usuarioLogado;
    private final PedidosDeSugestao pedidos;
    private final LimiteDeSugestoes limite;
    private final BloqueioDeDadosPessoais dadosPessoais;
    private final TransactionTemplate transacao;

    SugestaoDeQuizzes(
            AdaptadorDeIa adaptador,
            Cenarios cenarios,
            UsuarioLogado usuarioLogado,
            PedidosDeSugestao pedidos,
            LimiteDeSugestoes limite,
            BloqueioDeDadosPessoais dadosPessoais,
            TransactionTemplate transacao) {
        this.adaptador = adaptador;
        this.cenarios = cenarios;
        this.usuarioLogado = usuarioLogado;
        this.pedidos = pedidos;
        this.limite = limite;
        this.dadosPessoais = dadosPessoais;
        this.transacao = transacao;
    }

    /**
     * @return o cenário com o quiz sugerido no rascunho
     * @throws CenarioNaoEncontrado se o cenário não existir
     * @throws AccessDeniedException se quem pede não for o autor
     * @throws br.ufg.inf.labsimulacoes.cenarios.dominio.SugestaoDeQuizNaoPermitida antes de chamar a IA, se
     *     o rascunho já tiver quiz ou não tiver habilidade BNCC
     * @throws br.ufg.inf.labsimulacoes.cenarios.dominio.CenarioForaDeRascunho antes de chamar a IA, se a
     *     versão não estiver em rascunho
     * @throws br.ufg.inf.labsimulacoes.ia.TextoComDadoPessoal antes de chamar a IA e de contar o pedido, se
     *     o texto livre do rascunho tiver e-mail, telefone, CPF ou endereço (RN-13); as fontes não entram
     *     ({@link PedidoDeQuiz#textoParaConferir()})
     * @throws br.ufg.inf.labsimulacoes.cenarios.dominio.LimiteDeSugestoesAtingido antes de chamar a IA
     * @throws br.ufg.inf.labsimulacoes.ia.FalhaNoProvedorDeIa se o provedor falhar ou não devolver um quiz
     * @throws br.ufg.inf.labsimulacoes.cenarios.dominio.QuizSugeridoInvalido se a IA devolver menos de 3
     *     questões no formato do RN-26; nada é gravado
     * @throws br.ufg.inf.labsimulacoes.ia.SugestaoDesligada se o ambiente não definiu o modelo da sugestão
     */
    public Cenario sugerir(long cenarioId) {
        long quemPede = usuarioLogado.id();
        Cenario cenario = cenarios.buscar(cenarioId).orElseThrow(() -> new CenarioNaoEncontrado(cenarioId));
        if (!cenario.temAutor(quemPede)) {
            throw new AccessDeniedException("Só o autor pede o quiz do rascunho à IA");
        }
        cenario.exigirSugestaoDeQuiz(quemPede);
        PedidoDeQuiz pedido = QuizDaIa.pedidoDo(cenario.versao().conteudo());
        dadosPessoais.exigirSemDadoPessoal(pedido.textoParaConferir());
        limite.exigirDentro(pedidos.registrar(quemPede, limite.janela()));

        SugestaoDeQuiz sugestao = adaptador.sugerirQuiz(pedido);

        return transacao.execute(status -> {
            Cenario atual = cenarios.buscarParaAlterar(cenarioId).orElseThrow(() -> new CenarioNaoEncontrado(cenarioId));
            QuizDoCenario quiz = QuizDaIa.quizDa(sugestao, atual.versao().conteudo());
            return cenarios.salvar(atual.comQuizSugerido(quemPede, quiz));
        });
    }
}
