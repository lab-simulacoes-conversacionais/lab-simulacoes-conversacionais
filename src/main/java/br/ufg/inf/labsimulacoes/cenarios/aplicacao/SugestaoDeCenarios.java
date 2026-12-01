package br.ufg.inf.labsimulacoes.cenarios.aplicacao;

import br.ufg.inf.labsimulacoes.acesso.UsuarioLogado;
import br.ufg.inf.labsimulacoes.cenarios.dominio.Cenario;
import br.ufg.inf.labsimulacoes.cenarios.dominio.ConteudoDoCenario;
import br.ufg.inf.labsimulacoes.cenarios.dominio.Cenarios;
import br.ufg.inf.labsimulacoes.cenarios.dominio.Habilidades;
import br.ufg.inf.labsimulacoes.cenarios.dominio.LimiteDeSugestoes;
import br.ufg.inf.labsimulacoes.cenarios.dominio.PedidoDeSugestaoDeCenario;
import br.ufg.inf.labsimulacoes.cenarios.dominio.PedidosDeSugestao;
import br.ufg.inf.labsimulacoes.cenarios.dominio.QuizSugeridoInvalido;
import br.ufg.inf.labsimulacoes.cenarios.dominio.RoteiroDoCenario;
import br.ufg.inf.labsimulacoes.cenarios.dominio.VinculoCurricular;
import br.ufg.inf.labsimulacoes.ia.AdaptadorDeIa;
import br.ufg.inf.labsimulacoes.ia.BloqueioDeDadosPessoais;
import br.ufg.inf.labsimulacoes.ia.FalhaNoProvedorDeIa;
import br.ufg.inf.labsimulacoes.ia.PedidoDeSugestao;
import br.ufg.inf.labsimulacoes.ia.RoteiroSugerido;
import br.ufg.inf.labsimulacoes.ia.SugestaoDeCenario;
import br.ufg.inf.labsimulacoes.ia.SugestaoDesligada;
import br.ufg.inf.labsimulacoes.ia.TextoComDadoPessoal;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;

/**
 * Sugestão de cenário pela IA (RF-07). O resultado entra como um cenário novo, em Rascunho e marcado
 * "Sugerido por IA", com quem pediu como autor; daí ele ajusta e envia à curadoria como qualquer
 * rascunho (RN-04, RN-05). Este caso de uso só cria cenários: nunca altera, aprova ou publica um que já
 * existe.
 *
 * <p>O rascunho sai com o quiz (RF-07, RF-27): com o roteiro pronto, a IA sugere o quiz pelo prompt
 * próprio, e as questões no formato do RN-26 entram marcadas para o curador conferir (RN-04). O quiz é um
 * complemento: se ele falhar por um motivo esperado, o rascunho é salvo sem quiz, porque o roteiro já foi
 * pago, e o autor pode pedir o quiz depois pelo editor. As duas chamadas contam como um pedido só no
 * limite (RNF-13).
 *
 * <p>Não abre transação: a geração leva segundos, e a gravação do rascunho tem a própria. Se o provedor
 * falhar, nada é gravado e a {@link FalhaNoProvedorDeIa} chega a quem chamou.
 */
@Service
@PreAuthorize("hasAnyRole('PROFESSOR', 'CURADOR')")
public class SugestaoDeCenarios {

    private static final Logger LOG = LoggerFactory.getLogger(SugestaoDeCenarios.class);

    private final AdaptadorDeIa adaptador;
    private final Cenarios cenarios;
    private final Habilidades habilidades;
    private final UsuarioLogado usuarioLogado;
    private final PedidosDeSugestao pedidos;
    private final LimiteDeSugestoes limite;
    private final BloqueioDeDadosPessoais dadosPessoais;

    SugestaoDeCenarios(
            AdaptadorDeIa adaptador,
            Cenarios cenarios,
            Habilidades habilidades,
            UsuarioLogado usuarioLogado,
            PedidosDeSugestao pedidos,
            LimiteDeSugestoes limite,
            BloqueioDeDadosPessoais dadosPessoais) {
        this.adaptador = adaptador;
        this.cenarios = cenarios;
        this.habilidades = habilidades;
        this.usuarioLogado = usuarioLogado;
        this.pedidos = pedidos;
        this.limite = limite;
        this.dadosPessoais = dadosPessoais;
    }

    /**
     * @throws br.ufg.inf.labsimulacoes.cenarios.dominio.HabilidadesForaDoCatalogo antes de chamar o
     *     provedor, para um código errado não gastar tokens
     * @throws br.ufg.inf.labsimulacoes.ia.TextoComDadoPessoal antes de chamar o provedor e de contar o
     *     pedido no limite, se o tema tiver e-mail, telefone, CPF ou endereço (RN-13)
     * @throws br.ufg.inf.labsimulacoes.cenarios.dominio.LimiteDeSugestoesAtingido antes de chamar o
     *     provedor, se o usuário já pediu todas as sugestões da janela (RNF-13). Um pedido que chega ao
     *     provedor conta mesmo se ele falhar, porque os tokens já foram gastos
     * @throws br.ufg.inf.labsimulacoes.ia.FalhaNoProvedorDeIa se o provedor falhar ou devolver algo que
     *     não vira um roteiro
     * @throws br.ufg.inf.labsimulacoes.ia.SugestaoDesligada se o ambiente não definiu o modelo da
     *     sugestão
     */
    public Cenario sugerir(PedidoDeSugestaoDeCenario pedido) {
        if (pedido == null) {
            throw new IllegalArgumentException("O pedido de sugestão é obrigatório");
        }
        habilidades.exigirNoCatalogo(pedido.curriculo().habilidades());
        dadosPessoais.exigirSemDadoPessoal(pedido.tema());
        long quemPediu = usuarioLogado.id();
        limite.exigirDentro(pedidos.registrar(quemPediu, limite.janela()));

        SugestaoDeCenario sugestao = adaptador.sugerirCenario(paraOAdaptador(pedido));

        RoteiroSugerido roteiro = sugestao.roteiro();
        var conteudo = pedido.conteudoSugerido(
                roteiro.titulo(), paraORoteiro(roteiro), roteiro.faixaEtaria(), roteiro.duracaoPrevistaMin());
        return cenarios.salvar(Cenario.sugeridoPelaIa(quemPediu, comQuiz(conteudo), sugestao.metadadosId()));
    }

    /**
     * O conteúdo com o quiz sugerido, ou sem quiz se a sugestão dele falhar por um motivo esperado: provedor
     * fora do ar, menos de 3 questões no formato (RN-26), um dado pessoal inventado pela IA no roteiro (RN-13)
     * ou o modelo da sugestão desligado. Qualquer outro erro é bug e chega a quem chamou, em vez de virar um
     * rascunho sem quiz que ninguém nota. O motivo vai para o log só pelo tipo, sem o texto do rascunho.
     */
    private ConteudoDoCenario comQuiz(ConteudoDoCenario conteudo) {
        try {
            return conteudo.comQuiz(QuizDaIa.quizDa(adaptador.sugerirQuiz(QuizDaIa.pedidoDo(conteudo)), conteudo));
        } catch (FalhaNoProvedorDeIa | QuizSugeridoInvalido | TextoComDadoPessoal | SugestaoDesligada semQuiz) {
            LOG.warn("O cenário sugerido foi salvo sem quiz: {}", semQuiz.getClass().getSimpleName());
            return conteudo;
        }
    }

    private static PedidoDeSugestao paraOAdaptador(PedidoDeSugestaoDeCenario pedido) {
        VinculoCurricular curriculo = pedido.curriculo();
        return new PedidoDeSugestao(
                pedido.tema(), curriculo.componente(), curriculo.etapa(), curriculo.ano(), curriculo.habilidades());
    }

    private static RoteiroDoCenario paraORoteiro(RoteiroSugerido roteiro) {
        return new RoteiroDoCenario(
                roteiro.personagem(),
                roteiro.papelDaIa(),
                roteiro.contexto(),
                roteiro.objetivos(),
                roteiro.limitesDeAssunto(),
                roteiro.fontes(),
                roteiro.perguntasDisparadoras());
    }
}
