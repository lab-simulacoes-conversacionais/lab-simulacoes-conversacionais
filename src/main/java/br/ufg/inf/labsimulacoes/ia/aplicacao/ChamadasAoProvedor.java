package br.ufg.inf.labsimulacoes.ia.aplicacao;

import br.ufg.inf.labsimulacoes.ia.AdaptadorDeIa;
import br.ufg.inf.labsimulacoes.ia.FalhaNoProvedorDeIa;
import br.ufg.inf.labsimulacoes.ia.FinalidadeDoConsumo;
import br.ufg.inf.labsimulacoes.ia.MetricasDaIa;
import br.ufg.inf.labsimulacoes.ia.PedidoDeFala;
import br.ufg.inf.labsimulacoes.ia.PedidoDeQuiz;
import br.ufg.inf.labsimulacoes.ia.PedidoDeSugestao;
import br.ufg.inf.labsimulacoes.ia.QuizSugerido;
import br.ufg.inf.labsimulacoes.ia.RespostaDoPersonagem;
import br.ufg.inf.labsimulacoes.ia.ResultadoDaModeracao;
import br.ufg.inf.labsimulacoes.ia.RoteiroSugerido;
import br.ufg.inf.labsimulacoes.ia.SugestaoDeCenario;
import br.ufg.inf.labsimulacoes.ia.SugestaoDeQuiz;
import br.ufg.inf.labsimulacoes.ia.dominio.Geracao;
import br.ufg.inf.labsimulacoes.ia.dominio.MetadadosDaResposta;
import br.ufg.inf.labsimulacoes.ia.dominio.MontadorDePrompt;
import br.ufg.inf.labsimulacoes.ia.dominio.PromptMontado;
import br.ufg.inf.labsimulacoes.ia.dominio.ProvedorDeIa;
import br.ufg.inf.labsimulacoes.ia.dominio.RegistroDeMetadados;
import br.ufg.inf.labsimulacoes.ia.dominio.PrecosPorUso;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;

/**
 * Porta do adaptador de IA: monta o prompt, chama o provedor e grava os metadados de cada resposta
 * gerada (RNF-10, RNF-13).
 *
 * <p>Não abre transação: a resposta em streaming pode levar segundos, e a gravação dos metadados é uma
 * linha só. A latência conta do pedido ao provedor até o fim da resposta.
 *
 * <p>Cada etapa vira uma observação {@value #OBSERVACAO}, com a etapa na chave {@value #CHAVE}, para
 * separar onde vai o tempo até a primeira frase na tela (RNF-03): a montagem do prompt, a espera até o
 * primeiro trecho do modelo, a geração inteira, a sugestão de cenário, a de quiz e cada moderação.
 *
 * <p>O consumo de cada resposta gravada também vai para o Micrometer (RNF-13): {@value #CUSTO} em dólares
 * e {@value #TOKENS}, por finalidade e modelo, e {@value #FALHA} quando o provedor responde sem nada
 * aproveitável. Nenhum id de sessão, usuário ou cenário vira tag. Os contadores somam desde a subida da
 * aplicação; o custo do dia vem do banco ({@link br.ufg.inf.labsimulacoes.ia.ConsumoDaIa}).
 *
 * <p>Issue #120: {@value #ERROS} conta as chamadas à IA que falharam, por {@value #OPERACAO} (fala, moderação,
 * sugestão de cenário e de quiz) e {@value #MOTIVO} (o provedor falhou, ou a resposta veio sem conteúdo), inclusive o
 * stream que cai no meio. Não conta o erro de quem recebe os trechos, como a tela que fechou, nem o que não é chamada,
 * como o dado pessoal ou a sugestão desligada. Os contadores são registrados uma vez, na criação; só têm tags de
 * valores fixos. O {@value #FALHA} continua como era, só com as respostas sem conteúdo.
 *
 * <p>A pergunta da fala, o tema da sugestão e o texto livre do rascunho mandado para o quiz passam de novo
 * pelo bloqueio de dados pessoais antes de ir ao provedor (RN-13), como segunda barreira atrás do caso de
 * uso. A moderação fica de fora, porque também recebe frases geradas pela IA, que ninguém pode reescrever.
 */
@Service
@PreAuthorize("hasAnyRole('PROFESSOR', 'CURADOR')")
public class ChamadasAoProvedor implements AdaptadorDeIa {

    public static final String OBSERVACAO = "lab.ia.chamada";
    public static final String CHAVE = "etapa";

    static final String MONTAGEM_DO_PROMPT = "montagem-do-prompt";
    static final String ESPERA_DO_PRIMEIRO_TRECHO = "espera-do-primeiro-trecho";
    static final String GERACAO = "geracao";
    static final String MODERACAO = "moderacao";
    static final String SUGESTAO = "sugestao";
    static final String SUGESTAO_DE_QUIZ = "sugestao-de-quiz";

    public static final String CUSTO = "lab.ia.custo";
    public static final String TOKENS = "lab.ia.tokens";
    public static final String FALHA = "lab.ia.falha";
    public static final String FINALIDADE = "finalidade";
    public static final String MODELO = "modelo";
    public static final String TIPO = "tipo";
    public static final String MOTIVO = "motivo";

    public static final String ERROS = MetricasDaIa.ERROS;
    public static final String OPERACAO = "operacao";
    static final String OPERACAO_FALA = "fala";
    static final String OPERACAO_MODERACAO = "moderacao";
    static final String OPERACAO_SUGESTAO = "sugestao";
    static final String OPERACAO_SUGESTAO_DE_QUIZ = "sugestao-de-quiz";
    static final String DO_PROVEDOR = "provedor";

    static final String SEM_FINALIDADE = "nao-informada";
    static final String RESPOSTA_VAZIA = "resposta-vazia";
    static final String SEM_ROTEIRO = "sem-roteiro";
    static final String SEM_QUIZ = "sem-quiz";

    private final ProvedorDeIa provedor;
    private final MontadorDePrompt montador;
    private final RegistroDeMetadados registro;
    private final PrecosPorUso precos;
    private final ObservationRegistry observacoes;
    private final MeterRegistry metricas;
    /** Os contadores de {@value #ERROS}, pela operação e o motivo, registrados uma vez. */
    private final Map<String, Counter> erros;

    ChamadasAoProvedor(
            ProvedorDeIa provedor,
            MontadorDePrompt montador,
            RegistroDeMetadados registro,
            PrecosPorUso precos,
            ObservationRegistry observacoes,
            MeterRegistry metricas) {
        this.provedor = provedor;
        this.montador = montador;
        this.registro = registro;
        this.precos = precos;
        this.observacoes = observacoes;
        this.metricas = metricas;
        this.erros = Map.of(
                chave(OPERACAO_FALA, DO_PROVEDOR), erro(metricas, OPERACAO_FALA, DO_PROVEDOR),
                chave(OPERACAO_FALA, RESPOSTA_VAZIA), erro(metricas, OPERACAO_FALA, RESPOSTA_VAZIA),
                chave(OPERACAO_MODERACAO, DO_PROVEDOR), erro(metricas, OPERACAO_MODERACAO, DO_PROVEDOR),
                chave(OPERACAO_SUGESTAO, DO_PROVEDOR), erro(metricas, OPERACAO_SUGESTAO, DO_PROVEDOR),
                chave(OPERACAO_SUGESTAO, SEM_ROTEIRO), erro(metricas, OPERACAO_SUGESTAO, SEM_ROTEIRO),
                chave(OPERACAO_SUGESTAO_DE_QUIZ, DO_PROVEDOR), erro(metricas, OPERACAO_SUGESTAO_DE_QUIZ, DO_PROVEDOR),
                chave(OPERACAO_SUGESTAO_DE_QUIZ, SEM_QUIZ), erro(metricas, OPERACAO_SUGESTAO_DE_QUIZ, SEM_QUIZ));
    }

    @Override
    public RespostaDoPersonagem responder(PedidoDeFala pedido, Consumer<String> aoReceberTrecho) {
        if (pedido == null || aoReceberTrecho == null) {
            throw new IllegalArgumentException("O pedido e quem recebe os trechos são obrigatórios");
        }
        BloqueioPorPadroes.exigir(pedido.pergunta(), metricas);
        PromptMontado prompt = medir(MONTAGEM_DO_PROMPT, () -> montador.daFala(pedido));
        long inicio = System.nanoTime();
        var consumidor = new ConsumidorObservado(aoReceberTrecho);
        Geracao<String> geracao;
        try {
            geracao = gerar(prompt, consumidor);
        } catch (FalhaNoProvedorDeIa e) {
            // A falha que saiu de quem recebe os trechos não é do provedor e não conta.
            if (!consumidor.lancou()) {
                contarErro(OPERACAO_FALA, DO_PROVEDOR);
            }
            throw e;
        }
        long metadadosId = registrar(prompt, geracao, inicio, pedido.finalidade(), pedido.referenciaId()).id();
        if (geracao.conteudo() == null || geracao.conteudo().isBlank()) {
            contarFalha(RESPOSTA_VAZIA);
            contarErro(OPERACAO_FALA, RESPOSTA_VAZIA);
            throw new FalhaNoProvedorDeIa("O provedor de IA devolveu uma resposta vazia", null);
        }
        return new RespostaDoPersonagem(geracao.conteudo(), metadadosId);
    }

    @Override
    public SugestaoDeCenario sugerirCenario(PedidoDeSugestao pedido) {
        if (pedido == null) {
            throw new IllegalArgumentException("O pedido de sugestão é obrigatório");
        }
        BloqueioPorPadroes.exigir(pedido.tema(), metricas);
        PromptMontado prompt = montador.daSugestao(pedido);
        long inicio = System.nanoTime();
        Geracao<RoteiroSugerido> geracao = doProvedor(OPERACAO_SUGESTAO,
                () -> medir(SUGESTAO, () -> provedor.sugerirRoteiro(prompt)));
        long metadadosId = registrar(prompt, geracao, inicio, FinalidadeDoConsumo.SUGESTAO, null).id();
        if (geracao.conteudo() == null) {
            contarFalha(SEM_ROTEIRO);
            contarErro(OPERACAO_SUGESTAO, SEM_ROTEIRO);
            throw new FalhaNoProvedorDeIa("O provedor de IA não devolveu um roteiro", null);
        }
        return new SugestaoDeCenario(geracao.conteudo(), metadadosId);
    }

    /** O texto livre do rascunho passa pelo bloqueio; as fontes, não ({@link PedidoDeQuiz#textoParaConferir()}). */
    @Override
    public SugestaoDeQuiz sugerirQuiz(PedidoDeQuiz pedido) {
        if (pedido == null) {
            throw new IllegalArgumentException("O pedido de quiz é obrigatório");
        }
        BloqueioPorPadroes.exigir(pedido.textoParaConferir(), metricas);
        PromptMontado prompt = montador.doQuiz(pedido);
        long inicio = System.nanoTime();
        Geracao<QuizSugerido> geracao = doProvedor(OPERACAO_SUGESTAO_DE_QUIZ,
                () -> medir(SUGESTAO_DE_QUIZ, () -> provedor.sugerirQuiz(prompt)));
        long metadadosId = registrar(prompt, geracao, inicio, FinalidadeDoConsumo.SUGESTAO_DE_QUIZ, null).id();
        if (geracao.conteudo() == null) {
            contarFalha(SEM_QUIZ);
            contarErro(OPERACAO_SUGESTAO_DE_QUIZ, SEM_QUIZ);
            throw new FalhaNoProvedorDeIa("O provedor de IA não devolveu um quiz", null);
        }
        return new SugestaoDeQuiz(geracao.conteudo(), metadadosId);
    }

    @Override
    public ResultadoDaModeracao moderar(String texto) {
        if (texto == null || texto.isBlank()) {
            throw new IllegalArgumentException("O texto a moderar é obrigatório");
        }
        return doProvedor(OPERACAO_MODERACAO, () -> medir(MODERACAO, () -> provedor.moderar(texto)));
    }

    /** Uma chamada ao provedor; a falha dele conta em {@value #ERROS} com a operação, e segue sem mudança. */
    private <T> T doProvedor(String operacao, Supplier<T> chamada) {
        try {
            return chamada.get();
        } catch (FalhaNoProvedorDeIa e) {
            contarErro(operacao, DO_PROVEDOR);
            throw e;
        }
    }

    /**
     * A espera pelo primeiro trecho para no primeiro trecho, antes de ele seguir para quem chamou. Se o
     * provedor falhar ou terminar sem nenhum trecho, ela para com o erro, para não contar como uma espera
     * que deu certo.
     */
    private Geracao<String> gerar(PromptMontado prompt, Consumer<String> aoReceberTrecho) {
        var espera = new EsperaDoPrimeiroTrecho(observacao(ESPERA_DO_PRIMEIRO_TRECHO).start());
        try {
            Geracao<String> geracao = medir(GERACAO, () -> provedor.conversar(prompt, trecho -> {
                espera.chegouOPrimeiroTrecho();
                aoReceberTrecho.accept(trecho);
            }));
            espera.terminouSemTrecho();
            return geracao;
        } catch (RuntimeException e) {
            espera.falhouSemTrecho(e);
            throw e;
        } finally {
            espera.fechar();
        }
    }

    /**
     * A observação da espera pelo primeiro trecho, parada uma vez só: sem erro, no primeiro trecho, ou com o erro, se
     * a geração terminou ou falhou antes dele. Em qualquer outra saída, como um {@link Error}, {@link #fechar()} a
     * para sem erro. Usada só na thread que lê o stream.
     */
    private static final class EsperaDoPrimeiroTrecho {

        private final Observation observacao;
        private boolean parada;

        EsperaDoPrimeiroTrecho(Observation observacao) {
            this.observacao = observacao;
        }

        void chegouOPrimeiroTrecho() {
            if (!parada) {
                parada = true;
                observacao.stop();
            }
        }

        /** O provedor terminou sem mandar nenhum trecho: não conta como uma espera que deu certo. */
        void terminouSemTrecho() {
            if (!parada) {
                pararComErro(new FalhaNoProvedorDeIa("O provedor terminou sem nenhum trecho", null));
            }
        }

        void falhouSemTrecho(RuntimeException erro) {
            if (!parada) {
                pararComErro(erro);
            }
        }

        /** Para a observação, sem erro, se nenhuma das saídas acima já a parou; chamado em qualquer saída. */
        void fechar() {
            if (!parada) {
                parada = true;
                observacao.stop();
            }
        }

        private void pararComErro(Throwable erro) {
            parada = true;
            observacao.error(erro);
            observacao.stop();
        }
    }

    private <T> T medir(String etapa, Supplier<T> chamada) {
        return observacao(etapa).observe(chamada);
    }

    private Observation observacao(String etapa) {
        return Observation.createNotStarted(OBSERVACAO, observacoes).lowCardinalityKeyValue(CHAVE, etapa);
    }

    private MetadadosDaResposta registrar(
            PromptMontado prompt, Geracao<?> geracao, long inicio, FinalidadeDoConsumo finalidade, Long referenciaId) {
        Duration latencia = Duration.ofNanos(System.nanoTime() - inicio);
        MetadadosDaResposta gravados = registro.gravar(MetadadosDaResposta.daChamada(provedor.nome(),
                geracao.modelo(), geracao.parametros(), prompt.versao(), geracao.uso(), precos.para(finalidade), latencia,
                finalidade, referenciaId));
        contarConsumo(gravados);
        return gravados;
    }

    /** Tokens e custo desconhecidos não somam nada: o banco guarda quantas respostas ficaram sem custo. */
    private void contarConsumo(MetadadosDaResposta gravados) {
        String finalidade = paraTag(gravados.finalidade());
        if (gravados.uso().tokensEntrada() != null) {
            tokens(finalidade, gravados.modelo(), "entrada").increment(gravados.uso().tokensEntrada());
        }
        if (gravados.uso().tokensSaida() != null) {
            tokens(finalidade, gravados.modelo(), "saida").increment(gravados.uso().tokensSaida());
        }
        BigDecimal custo = gravados.custo();
        if (custo != null) {
            Counter.builder(CUSTO)
                    .description("Custo das respostas da IA, em dólares (RNF-13)")
                    .baseUnit("usd")
                    .tag(FINALIDADE, finalidade)
                    .tag(MODELO, gravados.modelo())
                    .register(metricas)
                    .increment(custo.doubleValue());
        }
    }

    private Counter tokens(String finalidade, String modelo, String tipo) {
        return Counter.builder(TOKENS)
                .description("Tokens das respostas da IA (RNF-13)")
                .baseUnit("tokens")
                .tag(FINALIDADE, finalidade)
                .tag(MODELO, modelo)
                .tag(TIPO, tipo)
                .register(metricas);
    }

    private void contarFalha(String motivo) {
        Counter.builder(FALHA)
                .description("Respostas da IA sem nada aproveitável, já com o consumo registrado (RNF-13)")
                .tag(MOTIVO, motivo)
                .register(metricas)
                .increment();
    }

    private void contarErro(String operacao, String motivo) {
        erros.get(chave(operacao, motivo)).increment();
    }

    private static String chave(String operacao, String motivo) {
        return operacao + "/" + motivo;
    }

    private static Counter erro(MeterRegistry metricas, String operacao, String motivo) {
        return Counter.builder(ERROS)
                .description("Chamadas à IA que falharam: o provedor falhou ou a resposta veio sem conteúdo (#120)")
                .tag(OPERACAO, operacao)
                .tag(MOTIVO, motivo)
                .register(metricas);
    }

    /** Repassa os trechos e lembra se quem os recebe lançou, para a falha dele não contar como do provedor. */
    private static final class ConsumidorObservado implements Consumer<String> {

        private final Consumer<String> destino;
        private boolean lancou;

        ConsumidorObservado(Consumer<String> destino) {
            this.destino = destino;
        }

        @Override
        public void accept(String trecho) {
            try {
                destino.accept(trecho);
            } catch (RuntimeException e) {
                lancou = true;
                throw e;
            }
        }

        boolean lancou() {
            return lancou;
        }
    }

    static String paraTag(FinalidadeDoConsumo finalidade) {
        return finalidade == null ? SEM_FINALIDADE : finalidade.name().toLowerCase(Locale.ROOT).replace('_', '-');
    }
}
