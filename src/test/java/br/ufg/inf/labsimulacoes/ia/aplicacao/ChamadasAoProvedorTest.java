package br.ufg.inf.labsimulacoes.ia.aplicacao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import br.ufg.inf.labsimulacoes.ObservacoesGravadas;
import br.ufg.inf.labsimulacoes.ObservacoesGravadas.Observada;
import br.ufg.inf.labsimulacoes.ia.CenarioDaConversa;
import br.ufg.inf.labsimulacoes.ia.CenariosDeTeste;
import br.ufg.inf.labsimulacoes.ia.FalhaNoProvedorDeIa;
import br.ufg.inf.labsimulacoes.ia.FinalidadeDoConsumo;
import br.ufg.inf.labsimulacoes.ia.PedidoDeFala;
import br.ufg.inf.labsimulacoes.ia.PedidoDeQuiz;
import br.ufg.inf.labsimulacoes.ia.PedidoDeSugestao;
import br.ufg.inf.labsimulacoes.ia.QuestaoSugerida;
import br.ufg.inf.labsimulacoes.ia.QuizSugerido;
import br.ufg.inf.labsimulacoes.ia.RespostaDoPersonagem;
import br.ufg.inf.labsimulacoes.ia.ResultadoDaModeracao;
import br.ufg.inf.labsimulacoes.ia.RoteiroSugerido;
import br.ufg.inf.labsimulacoes.ia.SugestaoDeCenario;
import br.ufg.inf.labsimulacoes.ia.SugestaoDeQuiz;
import br.ufg.inf.labsimulacoes.ia.SugestaoDesligada;
import br.ufg.inf.labsimulacoes.ia.TextoComDadoPessoal;
import br.ufg.inf.labsimulacoes.ia.TipoDeDadoPessoal;
import br.ufg.inf.labsimulacoes.ia.dominio.Geracao;
import br.ufg.inf.labsimulacoes.ia.dominio.MetadadosDaResposta;
import br.ufg.inf.labsimulacoes.ia.dominio.PrecosPorUso;
import br.ufg.inf.labsimulacoes.ia.dominio.PromptMontado;
import br.ufg.inf.labsimulacoes.ia.dominio.ProvedorDeIa;
import br.ufg.inf.labsimulacoes.ia.dominio.RegistroDeMetadados;
import br.ufg.inf.labsimulacoes.ia.dominio.TabelaDePrecos;
import br.ufg.inf.labsimulacoes.ia.dominio.TemplatesDeTeste;
import br.ufg.inf.labsimulacoes.ia.dominio.UsoDoModelo;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/** Caso de uso com o provedor e o registro simulados; o montador, os templates e a tabela de preços são os reais. */
class ChamadasAoProvedorTest {

    private static final CenarioDaConversa CENARIO = CenariosDeTeste.VOO_DO_14_BIS;
    private static final PedidoDeFala PEDIDO = new PedidoDeFala(CENARIO, List.of(), "Quem é você?");
    private static final TabelaDePrecos PRECOS = new TabelaDePrecos(new BigDecimal("1.00"), new BigDecimal("5.00"));
    /** A sugestão com outra tarifa, para os testes distinguirem qual foi usada. */
    private static final TabelaDePrecos PRECOS_DA_SUGESTAO =
            new TabelaDePrecos(new BigDecimal("0.50"), new BigDecimal("2.50"));
    private static final PedidoDeQuiz PEDIDO_DE_QUIZ = new PedidoDeQuiz(
            "O voo do 14-bis", "Santos Dumont", "Paris, 1906", "História", 8,
            List.of("Explicar o voo por meios próprios"), List.of("EF08HI03"), List.of());

    private ProvedorDeIa provedor;
    private RegistroDeMetadados registro;
    private ObservacoesGravadas observacoes;
    private SimpleMeterRegistry metricas;
    private ChamadasAoProvedor chamadas;

    @BeforeEach
    void criar() {
        provedor = mock(ProvedorDeIa.class);
        registro = mock(RegistroDeMetadados.class);
        when(provedor.nome()).thenReturn("openai");
        when(registro.gravar(any())).thenAnswer(gravacao -> gravacao.<MetadadosDaResposta>getArgument(0).comId(42));
        observacoes = new ObservacoesGravadas();
        metricas = new SimpleMeterRegistry();
        chamadas = new ChamadasAoProvedor(
                provedor, TemplatesDeTeste.montador(), registro, new PrecosPorUso(PRECOS, PRECOS_DA_SUGESTAO),
                observacoes.registro(), metricas);
    }

    @Test
    void respostaRepassaOsTrechosEGravaOsMetadados() {
        when(provedor.conversar(any(), any())).thenAnswer(chamada -> {
            Consumer<String> aoReceber = chamada.getArgument(1);
            aoReceber.accept("Sou ");
            aoReceber.accept("Santos Dumont.");
            return new Geracao<>("Sou Santos Dumont.", "gpt-6.1-terra-2026-10-01",
                    Map.of("reasoning_effort", "low"), new UsoDoModelo(316, 97));
        });
        List<String> trechos = new ArrayList<>();

        RespostaDoPersonagem resposta = chamadas.responder(PEDIDO, trechos::add);

        assertThat(trechos).containsExactly("Sou ", "Santos Dumont.");
        assertThat(resposta).isEqualTo(new RespostaDoPersonagem("Sou Santos Dumont.", 42));
        MetadadosDaResposta gravados = gravados();
        assertThat(gravados.provedor()).isEqualTo("openai");
        assertThat(gravados.modelo()).isEqualTo("gpt-6.1-terra-2026-10-01");
        assertThat(gravados.parametros()).containsExactly(Map.entry("reasoning_effort", "low"));
        assertThat(gravados.versaoPrompt()).isEqualTo(TemplatesDeTeste.PERSONAGEM);
        assertThat(gravados.uso()).isEqualTo(new UsoDoModelo(316, 97));
        assertThat(gravados.custo()).isEqualByComparingTo("0.000801");
        assertThat(gravados.latenciaMs()).isNotNegative();
    }

    @Test
    void promptEnviadoTerminaComAPerguntaDaTurma() {
        when(provedor.conversar(any(), any())).thenReturn(new Geracao<>("Olá.", "m", Map.of(), null));

        chamadas.responder(PEDIDO, trecho -> {});

        ArgumentCaptor<PromptMontado> prompt = ArgumentCaptor.forClass(PromptMontado.class);
        verify(provedor).conversar(prompt.capture(), any());
        assertThat(prompt.getValue().mensagens().getLast().texto()).isEqualTo("Quem é você?");
    }

    @Test
    void falhaDoProvedorNaoGravaMetadados() {
        when(provedor.conversar(any(), any())).thenThrow(new FalhaNoProvedorDeIa("fora do ar", null));

        assertThatThrownBy(() -> chamadas.responder(PEDIDO, trecho -> {})).isInstanceOf(FalhaNoProvedorDeIa.class);
        verify(registro, never()).gravar(any());
    }

    @Test
    void respostaVaziaFalhaDepoisDeGravarOsMetadados() {
        when(provedor.conversar(any(), any())).thenReturn(
                new Geracao<>(" ", "gpt-6.1-terra", Map.of(), new UsoDoModelo(316, 2048)));

        assertThatThrownBy(() -> chamadas.responder(PEDIDO, trecho -> {}))
                .isInstanceOf(FalhaNoProvedorDeIa.class)
                .hasMessageContaining("vazia");
        assertThat(gravados().uso()).isEqualTo(new UsoDoModelo(316, 2048));
    }

    @Test
    void erroDeQuemRecebeOsTrechosChegaSemMudancaESemMetadados() {
        var desconectou = new IllegalStateException("a tela fechou");
        when(provedor.conversar(any(), any())).thenAnswer(chamada -> {
            chamada.<Consumer<String>>getArgument(1).accept("Sou ");
            return null;
        });

        assertThatThrownBy(() -> chamadas.responder(PEDIDO, trecho -> {
                    throw desconectou;
                }))
                .isSameAs(desconectou);
        verify(registro, never()).gravar(any());
    }

    @Test
    void respostaExigePedidoEQuemRecebe() {
        assertThatThrownBy(() -> chamadas.responder(null, trecho -> {})).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> chamadas.responder(PEDIDO, null)).isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(registro);
    }

    @Test
    void sugestaoDevolveORoteiroEGravaOsMetadados() {
        var roteiro = new RoteiroSugerido("O voo do 14-bis", "Santos Dumont", null, null, null, null, null, null,
                null, 20);
        when(provedor.sugerirRoteiro(any())).thenReturn(
                new Geracao<>(roteiro, "gpt-6.1-terra", Map.of(), UsoDoModelo.desconhecido()));

        SugestaoDeCenario sugestao = chamadas.sugerirCenario(new PedidoDeSugestao("Voo", null, null, null, null));

        assertThat(sugestao).isEqualTo(new SugestaoDeCenario(roteiro, 42));
        MetadadosDaResposta gravados = gravados();
        assertThat(gravados.versaoPrompt()).isEqualTo(TemplatesDeTeste.SUGESTAO);
        assertThat(gravados.custo()).isNull();
    }

    /** RNF-13: os tokens de uma resposta que não virou roteiro ficam registrados. */
    @Test
    void sugestaoSemRoteiroFalhaDepoisDeGravarOsMetadados() {
        when(provedor.sugerirRoteiro(any())).thenReturn(
                new Geracao<>(null, "gpt-6.1-terra", Map.of(), new UsoDoModelo(500, 4000)));

        assertThatThrownBy(() -> chamadas.sugerirCenario(new PedidoDeSugestao("Voo", null, null, null, null)))
                .isInstanceOf(FalhaNoProvedorDeIa.class)
                .hasMessageContaining("roteiro");
        assertThat(gravados().uso()).isEqualTo(new UsoDoModelo(500, 4000));
    }

    @Test
    void falhaDoProvedorNaSugestaoNaoGravaMetadados() {
        when(provedor.sugerirRoteiro(any())).thenThrow(new FalhaNoProvedorDeIa("fora do ar", null));

        assertThatThrownBy(() -> chamadas.sugerirCenario(new PedidoDeSugestao("Voo", null, null, null, null)))
                .isInstanceOf(FalhaNoProvedorDeIa.class);
        verify(registro, never()).gravar(any());
    }

    @Test
    void sugestaoExigePedido() {
        assertThatThrownBy(() -> chamadas.sugerirCenario(null)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void moderacaoRepassaAoProvedorSemGravarMetadados() {
        var sinalizado = new ResultadoDaModeracao(true, List.of("violence"));
        when(provedor.moderar("texto")).thenReturn(sinalizado);

        assertThat(chamadas.moderar("texto")).isEqualTo(sinalizado);
        verifyNoInteractions(registro);
    }

    /** RN-13: a segunda barreira. A pergunta com dado pessoal não chega ao provedor nem gera metadados. */
    @Test
    void perguntaComDadoPessoalNaoChegaAoProvedor() {
        var pedido = new PedidoDeFala(CENARIO, List.of(), "Liguem para (62) 98765-4321");

        assertThatThrownBy(() -> chamadas.responder(pedido, trecho -> {}))
                .isInstanceOf(TextoComDadoPessoal.class)
                .hasMessageNotContaining("98765")
                .extracting(erro -> ((TextoComDadoPessoal) erro).tipo())
                .isEqualTo(TipoDeDadoPessoal.TELEFONE);
        verifyNoInteractions(provedor, registro);
        assertThat(bloqueios("telefone")).isEqualTo(1.0);
    }

    @Test
    void temaComDadoPessoalNaoChegaAoProvedor() {
        var pedido = new PedidoDeSugestao("Voo, escreva para fulano@exemplo.com", null, null, null, null);

        assertThatThrownBy(() -> chamadas.sugerirCenario(pedido))
                .isInstanceOf(TextoComDadoPessoal.class)
                .hasMessageNotContaining("fulano");
        verifyNoInteractions(provedor, registro);
        assertThat(bloqueios("email")).isEqualTo(1.0);
    }

    /** A métrica tem só a tag do tipo: nada de usuário, sessão ou texto. */
    @Test
    void metricaDoBloqueioTemSoOTipo() {
        assertThatThrownBy(() -> chamadas.responder(
                        new PedidoDeFala(CENARIO, List.of(), "CPF 123.456.789-00"), trecho -> {}))
                .isInstanceOf(TextoComDadoPessoal.class);

        assertThat(metricas.get(BloqueioPorPadroes.METRICA).counter().getId().getTags())
                .extracting(tag -> tag.getKey() + "=" + tag.getValue())
                .containsExactly("tipo=cpf");
    }

    /** A moderação recebe também frases da IA, que ninguém reescreve; ela fica fora do bloqueio. */
    @Test
    void moderacaoNaoPassaPeloBloqueio() {
        when(provedor.moderar(any())).thenReturn(ResultadoDaModeracao.aprovado());

        assertThat(chamadas.moderar("Morei na Rua das Flores, 123.").sinalizado()).isFalse();
        verify(provedor).moderar("Morei na Rua das Flores, 123.");
        assertThat(metricas.find(BloqueioPorPadroes.METRICA).counters()).isEmpty();
    }

    @Test
    void moderacaoExigeTexto() {
        assertThatThrownBy(() -> chamadas.moderar(" ")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> chamadas.moderar(null)).isInstanceOf(IllegalArgumentException.class);
        verify(provedor, never()).moderar(any());
    }

    @Test
    void respostaObservaMontagemEsperaDoPrimeiroTrechoEGeracao() {
        List<String> etapasNoPrimeiroTrecho = new ArrayList<>();
        when(provedor.conversar(any(), any())).thenAnswer(chamada -> {
            Consumer<String> aoReceber = chamada.getArgument(1);
            aoReceber.accept("Sou ");
            aoReceber.accept("Santos Dumont.");
            return new Geracao<>("Sou Santos Dumont.", "m", Map.of(), null);
        });

        chamadas.responder(PEDIDO, trecho -> {
            if (etapasNoPrimeiroTrecho.isEmpty()) {
                etapasNoPrimeiroTrecho.addAll(etapas());
            }
        });

        // A espera para no primeiro trecho, antes de ele chegar a quem chamou.
        assertThat(etapasNoPrimeiroTrecho).containsExactly("montagem-do-prompt", "espera-do-primeiro-trecho");
        assertThat(etapas()).containsExactly("montagem-do-prompt", "espera-do-primeiro-trecho", "geracao");
        assertThat(observacoes.paradas(ChamadasAoProvedor.OBSERVACAO)).allMatch(o -> o.erro() == null);
    }

    @Test
    void falhaAntesDoPrimeiroTrechoParaAEsperaComOErro() {
        var foraDoAr = new FalhaNoProvedorDeIa("fora do ar", null);
        when(provedor.conversar(any(), any())).thenThrow(foraDoAr);

        assertThatThrownBy(() -> chamadas.responder(PEDIDO, trecho -> {})).isSameAs(foraDoAr);

        assertThat(observada("espera-do-primeiro-trecho").erro()).isSameAs(foraDoAr);
        assertThat(observada("geracao").erro()).isSameAs(foraDoAr);
    }

    /**
     * Caracterização (issue #117): depois do primeiro trecho, a espera já parou sem erro, uma vez só; a falha do
     * provedor no meio do stream fica só na geração.
     */
    @Test
    void falhaDepoisDoPrimeiroTrechoNaoMarcaAEsperaComErro() {
        var caiu = new FalhaNoProvedorDeIa("caiu no meio", null);
        when(provedor.conversar(any(), any())).thenAnswer(chamada -> {
            chamada.<Consumer<String>>getArgument(1).accept("Sou ");
            throw caiu;
        });

        assertThatThrownBy(() -> chamadas.responder(PEDIDO, trecho -> {})).isSameAs(caiu);

        assertThat(esperas()).singleElement().satisfies(espera -> assertThat(espera.erro()).isNull());
        assertThat(observada("geracao").erro()).isSameAs(caiu);
    }

    /**
     * Caracterização (issue #117): a espera para antes de o primeiro trecho seguir para quem chamou, então o erro de
     * quem recebe esse trecho não a marca, e ela para uma vez só.
     */
    @Test
    void erroDeQuemRecebeOPrimeiroTrechoNaoMarcaAEspera() {
        var fechou = new IllegalStateException("a tela fechou");
        when(provedor.conversar(any(), any())).thenAnswer(chamada -> {
            chamada.<Consumer<String>>getArgument(1).accept("Sou ");
            return null;
        });

        assertThatThrownBy(() -> chamadas.responder(PEDIDO, trecho -> {
                    throw fechou;
                })).isSameAs(fechou);

        assertThat(esperas()).singleElement().satisfies(espera -> assertThat(espera.erro()).isNull());
        assertThat(observada("geracao").erro()).isSameAs(fechou);
    }

    /** Caracterização (issue #117): sem nenhum trecho, a espera para uma vez só, com o erro. */
    @Test
    void esperaSemTrechoParaUmaVezSo() {
        when(provedor.conversar(any(), any())).thenThrow(new FalhaNoProvedorDeIa("fora do ar", null));
        assertThatThrownBy(() -> chamadas.responder(PEDIDO, trecho -> {})).isInstanceOf(FalhaNoProvedorDeIa.class);

        assertThat(esperas()).singleElement().satisfies(espera -> assertThat(espera.erro()).isNotNull());
    }

    /**
     * Caracterização (issue #117): um Error do provedor, que não é RuntimeException, antes de qualquer trecho para a
     * espera uma vez só, sem erro registrado, como o finally do código anterior à refatoração, e se propaga sem
     * mudança.
     */
    @Test
    void errorAntesDoPrimeiroTrechoParaAEsperaSemErro() {
        var grave = new Error("erro de teste, que não é RuntimeException");
        when(provedor.conversar(any(), any())).thenThrow(grave);

        assertThatThrownBy(() -> chamadas.responder(PEDIDO, trecho -> {})).isSameAs(grave);

        assertThat(esperas()).singleElement().satisfies(espera -> assertThat(espera.erro()).isNull());
    }

    private List<Observada> esperas() {
        return observacoes.paradas(ChamadasAoProvedor.OBSERVACAO).stream()
                .filter(o -> "espera-do-primeiro-trecho".equals(o.valor(ChamadasAoProvedor.CHAVE)))
                .toList();
    }

    @Test
    void respostaSemTrechoParaAEsperaComErro() {
        when(provedor.conversar(any(), any())).thenReturn(new Geracao<>("", "m", Map.of(), null));

        assertThatThrownBy(() -> chamadas.responder(PEDIDO, trecho -> {})).isInstanceOf(FalhaNoProvedorDeIa.class);

        assertThat(observada("espera-do-primeiro-trecho").erro()).isInstanceOf(FalhaNoProvedorDeIa.class);
        assertThat(observada("geracao").erro()).isNull();
    }

    @Test
    void moderacaoEObservada() {
        when(provedor.moderar("texto")).thenReturn(new ResultadoDaModeracao(false, List.of()));

        chamadas.moderar("texto");

        assertThat(etapas()).containsExactly("moderacao");
    }

    /** RNF-13: a finalidade e a referência de quem chamou vão para os metadados. */
    @Test
    void respostaGravaAFinalidadeEAReferenciaDoPedido() {
        when(provedor.conversar(any(), any())).thenReturn(new Geracao<>("Olá.", "m", Map.of(), null));

        chamadas.responder(new PedidoDeFala(CENARIO, List.of(), "Oi", FinalidadeDoConsumo.FALA_EM_SALA, 7L), t -> {});

        assertThat(gravados().finalidade()).isEqualTo(FinalidadeDoConsumo.FALA_EM_SALA);
        assertThat(gravados().referenciaId()).isEqualTo(7L);
    }

    @Test
    void pedidoSemFinalidadeGravaOsMetadadosSemEla() {
        when(provedor.conversar(any(), any())).thenReturn(new Geracao<>("Olá.", "m", Map.of(), null));

        chamadas.responder(PEDIDO, trecho -> {});

        assertThat(gravados().finalidade()).isNull();
        assertThat(gravados().referenciaId()).isNull();
    }

    @Test
    void sugestaoGravaAFinalidadeSugestaoSemReferencia() {
        when(provedor.sugerirRoteiro(any())).thenReturn(new Geracao<>(roteiro(), "m", Map.of(), null));

        chamadas.sugerirCenario(new PedidoDeSugestao("Voo", null, null, null, null));

        assertThat(gravados().finalidade()).isEqualTo(FinalidadeDoConsumo.SUGESTAO);
        assertThat(gravados().referenciaId()).isNull();
    }

    /** RNF-13: custo e tokens por finalidade e modelo, sem nenhum id como tag. */
    @Test
    void consumoDaRespostaViraContadoresComAsTags() {
        when(provedor.conversar(any(), any())).thenReturn(
                new Geracao<>("Olá.", "gpt-6.1-terra", Map.of(), new UsoDoModelo(316, 97)));

        chamadas.responder(new PedidoDeFala(CENARIO, List.of(), "Oi", FinalidadeDoConsumo.FALA_EM_SALA, 7L), t -> {});

        assertThat(metricas.get(ChamadasAoProvedor.CUSTO)
                        .tags(ChamadasAoProvedor.FINALIDADE, "fala-em-sala", ChamadasAoProvedor.MODELO, "gpt-6.1-terra")
                        .counter().count())
                .isEqualTo(0.000801);
        assertThat(tokens("fala-em-sala", "entrada")).isEqualTo(316);
        assertThat(tokens("fala-em-sala", "saida")).isEqualTo(97);
        assertThat(metricas.getMeters())
                .filteredOn(m -> m.getId().getName().startsWith("lab.ia."))
                .allSatisfy(m -> assertThat(m.getId().getTags()).extracting(t -> t.getKey())
                        .isSubsetOf(ChamadasAoProvedor.FINALIDADE, ChamadasAoProvedor.MODELO, ChamadasAoProvedor.TIPO,
                                ChamadasAoProvedor.MOTIVO, ChamadasAoProvedor.CHAVE, "error"));
        assertThat(metricas.getMeters()).flatMap(m -> m.getId().getTags()).extracting(t -> t.getValue())
                .doesNotContain("7");
    }

    @Test
    void consumoSemFinalidadeContaComoNaoInformada() {
        when(provedor.conversar(any(), any())).thenReturn(
                new Geracao<>("Olá.", "m", Map.of(), new UsoDoModelo(10, 20)));

        chamadas.responder(PEDIDO, trecho -> {});

        assertThat(tokens("nao-informada", "entrada")).isEqualTo(10);
    }

    /** Sem tokens informados não há custo: nenhum contador de custo ou de tokens é criado. */
    @Test
    void consumoDesconhecidoNaoSomaNada() {
        when(provedor.conversar(any(), any())).thenReturn(new Geracao<>("Olá.", "m", Map.of(), null));

        chamadas.responder(PEDIDO, trecho -> {});

        assertThat(metricas.find(ChamadasAoProvedor.CUSTO).counters()).isEmpty();
        assertThat(metricas.find(ChamadasAoProvedor.TOKENS).counters()).isEmpty();
    }

    @Test
    void respostaVaziaContaComoFalha() {
        when(provedor.conversar(any(), any())).thenReturn(
                new Geracao<>(" ", "m", Map.of(), new UsoDoModelo(316, 2048)));

        assertThatThrownBy(() -> chamadas.responder(PEDIDO, trecho -> {})).isInstanceOf(FalhaNoProvedorDeIa.class);

        assertThat(falhas("resposta-vazia")).isEqualTo(1);
        assertThat(tokens("nao-informada", "saida")).isEqualTo(2048);
    }

    @Test
    void sugestaoSemRoteiroContaComoFalha() {
        when(provedor.sugerirRoteiro(any())).thenReturn(new Geracao<>(null, "m", Map.of(), new UsoDoModelo(5, 6)));

        assertThatThrownBy(() -> chamadas.sugerirCenario(new PedidoDeSugestao("Voo", null, null, null, null)))
                .isInstanceOf(FalhaNoProvedorDeIa.class);

        assertThat(falhas("sem-roteiro")).isEqualTo(1);
        assertThat(tokens("sugestao", "entrada")).isEqualTo(5);
    }

    @Test
    void respostaComConteudoNaoContaFalha() {
        when(provedor.conversar(any(), any())).thenReturn(new Geracao<>("Olá.", "m", Map.of(), null));

        chamadas.responder(PEDIDO, trecho -> {});

        assertThat(metricas.find(ChamadasAoProvedor.FALHA).counters()).isEmpty();
    }

    /** RNF-13: a sugestão também é medida, como etapa própria. */
    @Test
    void sugestaoEObservada() {
        when(provedor.sugerirRoteiro(any())).thenReturn(new Geracao<>(roteiro(), "m", Map.of(), null));

        chamadas.sugerirCenario(new PedidoDeSugestao("Voo", null, null, null, null));

        assertThat(etapas()).containsExactly("sugestao");
    }

    @Test
    void falhaDaSugestaoFicaNaObservacao() {
        when(provedor.sugerirRoteiro(any())).thenThrow(new FalhaNoProvedorDeIa("fora do ar", null));

        assertThatThrownBy(() -> chamadas.sugerirCenario(new PedidoDeSugestao("Voo", null, null, null, null)))
                .isInstanceOf(FalhaNoProvedorDeIa.class);

        assertThat(observada("sugestao").erro()).isInstanceOf(FalhaNoProvedorDeIa.class);
    }

    /**
     * RNF-13: cada uso tem a tarifa do que usa. A fala (na sala e no teste do curador) usa a tabela da
     * conversa; a sugestão, a própria, do nível de serviço padrão.
     */
    @Test
    void falaETesteDoCuradorUsamATarifaDaFala() {
        when(provedor.conversar(any(), any())).thenReturn(new Geracao<>("Olá.", "m", Map.of(), new UsoDoModelo(316, 97)));

        chamadas.responder(new PedidoDeFala(CENARIO, List.of(), "Oi", FinalidadeDoConsumo.TESTE_DO_CURADOR, 3L), t -> {});

        assertThat(gravados().custo()).isEqualByComparingTo("0.000801");
    }

    @Test
    void sugestaoUsaATarifaDaSugestao() {
        when(provedor.sugerirRoteiro(any())).thenReturn(new Geracao<>(roteiro(), "m", Map.of(), new UsoDoModelo(400, 100)));

        chamadas.sugerirCenario(new PedidoDeSugestao("Voo", null, null, null, null));

        // 400 × 0,50 + 100 × 2,50, por milhão; como fala, pela outra tabela, seriam 0,000900.
        assertThat(gravados().custo()).isEqualByComparingTo("0.000450");
        assertThat(metricas.get(ChamadasAoProvedor.CUSTO).tag(ChamadasAoProvedor.FINALIDADE, "sugestao").counter().count())
                .isEqualTo(0.00045);
    }

    // Sugestão de quiz (RF-27)

    @Test
    void quizDevolveAsQuestoesEGravaOsMetadados() {
        when(provedor.sugerirQuiz(any())).thenReturn(
                new Geracao<>(quiz(), "gpt-6.1-terra", Map.of(), UsoDoModelo.desconhecido()));

        SugestaoDeQuiz sugestao = chamadas.sugerirQuiz(PEDIDO_DE_QUIZ);

        assertThat(sugestao).isEqualTo(new SugestaoDeQuiz(quiz(), 42));
        MetadadosDaResposta gravados = gravados();
        assertThat(gravados.versaoPrompt()).isEqualTo(TemplatesDeTeste.QUIZ);
        assertThat(gravados.finalidade()).isEqualTo(FinalidadeDoConsumo.SUGESTAO_DE_QUIZ);
        assertThat(gravados.referenciaId()).isNull();
    }

    @Test
    void quizVaiAoProvedorComORascunhoNaMensagemDoUsuario() {
        when(provedor.sugerirQuiz(any())).thenReturn(new Geracao<>(quiz(), "m", Map.of(), null));

        chamadas.sugerirQuiz(PEDIDO_DE_QUIZ);

        ArgumentCaptor<PromptMontado> prompt = ArgumentCaptor.forClass(PromptMontado.class);
        verify(provedor).sugerirQuiz(prompt.capture());
        assertThat(prompt.getValue().versao()).isEqualTo(TemplatesDeTeste.QUIZ);
        assertThat(prompt.getValue().mensagens().getLast().texto())
                .startsWith("Cenário: O voo do 14-bis")
                .contains("Habilidades BNCC: EF08HI03");
    }

    /** RNF-13: os tokens de uma resposta que não virou quiz ficam registrados. */
    @Test
    void quizSemConteudoFalhaDepoisDeGravarOsMetadados() {
        when(provedor.sugerirQuiz(any())).thenReturn(new Geracao<>(null, "m", Map.of(), new UsoDoModelo(500, 4000)));

        assertThatThrownBy(() -> chamadas.sugerirQuiz(PEDIDO_DE_QUIZ))
                .isInstanceOf(FalhaNoProvedorDeIa.class)
                .hasMessageContaining("quiz");
        assertThat(gravados().uso()).isEqualTo(new UsoDoModelo(500, 4000));
        assertThat(falhas("sem-quiz")).isEqualTo(1);
        assertThat(tokens("sugestao-de-quiz", "saida")).isEqualTo(4000);
    }

    @Test
    void falhaDoProvedorNoQuizNaoGravaMetadadosEFicaNaObservacao() {
        when(provedor.sugerirQuiz(any())).thenThrow(new FalhaNoProvedorDeIa("fora do ar", null));

        assertThatThrownBy(() -> chamadas.sugerirQuiz(PEDIDO_DE_QUIZ)).isInstanceOf(FalhaNoProvedorDeIa.class);

        verify(registro, never()).gravar(any());
        assertThat(observada("sugestao-de-quiz").erro()).isInstanceOf(FalhaNoProvedorDeIa.class);
    }

    /** RN-13: o rascunho com dado pessoal não chega ao provedor nem gera metadados. */
    @Test
    void rascunhoComDadoPessoalNaoChegaAoProvedor() {
        var pedido = new PedidoDeQuiz("Voo", null, "Fale com fulano@exemplo.com", null, null, null,
                List.of("EF08HI03"), null);

        assertThatThrownBy(() -> chamadas.sugerirQuiz(pedido))
                .isInstanceOf(TextoComDadoPessoal.class)
                .hasMessageNotContaining("fulano");
        verifyNoInteractions(provedor, registro);
        assertThat(bloqueios("email")).isEqualTo(1.0);
    }

    /** RN-13: um ISBN de 10 dígitos nas fontes parece um telefone com DDD, mas as fontes não passam pelo bloqueio. */
    @Test
    void fontesComIsbnChegamAoProvedor() {
        when(provedor.sugerirQuiz(any())).thenReturn(new Geracao<>(quiz(), "m", Map.of(), null));
        var pedido = new PedidoDeQuiz("Voo", null, null, null, null, null, List.of("EF08HI03"),
                List.of("Os irmãos Wright e Santos Dumont, ISBN 8535902775"));

        chamadas.sugerirQuiz(pedido);

        verify(provedor).sugerirQuiz(any());
        assertThat(metricas.find(BloqueioPorPadroes.METRICA).counter()).isNull();
    }

    /** RNF-13: o quiz roda com o modelo da sugestão e paga a tarifa dela. */
    @Test
    void quizUsaATarifaDaSugestao() {
        when(provedor.sugerirQuiz(any())).thenReturn(new Geracao<>(quiz(), "m", Map.of(), new UsoDoModelo(400, 100)));

        chamadas.sugerirQuiz(PEDIDO_DE_QUIZ);

        assertThat(gravados().custo()).isEqualByComparingTo("0.000450");
        assertThat(etapas()).containsExactly("sugestao-de-quiz");
    }

    @Test
    void quizExigePedido() {
        assertThatThrownBy(() -> chamadas.sugerirQuiz(null)).isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(provedor, registro);
    }

    private static QuizSugerido quiz() {
        return new QuizSugerido(List.of(new QuestaoSugerida(
                "Em que cidade o 14-bis voou em 1906?", "EF08HI03", List.of("Paris", "Rio", "Lisboa", "Londres"), 0)));
    }

    private double tokens(String finalidade, String tipo) {
        return metricas.get(ChamadasAoProvedor.TOKENS)
                .tags(ChamadasAoProvedor.FINALIDADE, finalidade, ChamadasAoProvedor.TIPO, tipo)
                .counters().stream().mapToDouble(c -> c.count()).sum();
    }

    // ---------------------------------------------------------------------------------------------
    // Erros nas chamadas à IA (simulacao.ia.erros, issue #120)
    // ---------------------------------------------------------------------------------------------

    /** As sete séries existem desde a criação, com zero, e só têm a operação e o motivo como tags. */
    @Test
    void contadoresDeErroSaoRegistradosUmaVezNaCriacao() {
        assertThat(metricas.find(ChamadasAoProvedor.ERROS).counters()).hasSize(7)
                .allSatisfy(contador -> {
                    assertThat(contador.count()).isZero();
                    assertThat(contador.getId().getTags()).extracting(tag -> tag.getKey())
                            .containsExactlyInAnyOrder(ChamadasAoProvedor.OPERACAO, ChamadasAoProvedor.MOTIVO);
                });
    }

    /** O stream que cai no meio conta, como a falha antes do primeiro trecho (DT-01 da leitura de código). */
    @Test
    void falhaDoProvedorNoMeioDoStreamContaUmErroDaFala() {
        when(provedor.conversar(any(), any())).thenAnswer(chamada -> {
            chamada.<Consumer<String>>getArgument(1).accept("Sou ");
            throw new FalhaNoProvedorDeIa("caiu no meio", null);
        });

        assertThatThrownBy(() -> chamadas.responder(PEDIDO, trecho -> {})).isInstanceOf(FalhaNoProvedorDeIa.class);

        assertThat(erros("fala", "provedor")).isEqualTo(1);
    }

    @Test
    void falhaAntesDoPrimeiroTrechoContaUmErroDaFala() {
        when(provedor.conversar(any(), any())).thenThrow(new FalhaNoProvedorDeIa("fora do ar", null));

        assertThatThrownBy(() -> chamadas.responder(PEDIDO, trecho -> {})).isInstanceOf(FalhaNoProvedorDeIa.class);

        assertThat(erros("fala", "provedor")).isEqualTo(1);
    }

    /** A tela que fechou não é erro da IA, mesmo que quem recebe os trechos lance uma falha do provedor. */
    @Test
    void erroDeQuemRecebeOsTrechosNaoConta() {
        when(provedor.conversar(any(), any())).thenAnswer(chamada -> {
            chamada.<Consumer<String>>getArgument(1).accept("Sou ");
            return null;
        });

        assertThatThrownBy(() -> chamadas.responder(PEDIDO, trecho -> {
                    throw new IllegalStateException("a tela fechou");
                })).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> chamadas.responder(PEDIDO, trecho -> {
                    throw new FalhaNoProvedorDeIa("de quem recebe", null);
                })).isInstanceOf(FalhaNoProvedorDeIa.class);

        assertThat(metricas.find(ChamadasAoProvedor.ERROS).counters()).allSatisfy(c -> assertThat(c.count()).isZero());
    }

    /** A resposta vazia conta como erro da fala, e o lab.ia.falha continua contando como antes. */
    @Test
    void respostaVaziaContaNosDoisContadores() {
        when(provedor.conversar(any(), any())).thenReturn(new Geracao<>(" ", "m", Map.of(), new UsoDoModelo(1, 1)));

        assertThatThrownBy(() -> chamadas.responder(PEDIDO, trecho -> {})).isInstanceOf(FalhaNoProvedorDeIa.class);

        assertThat(erros("fala", "resposta-vazia")).isEqualTo(1);
        assertThat(erros("fala", "provedor")).isZero();
        assertThat(falhas(ChamadasAoProvedor.RESPOSTA_VAZIA)).isEqualTo(1);
    }

    /**
     * A falha da moderação de uma frase conta uma vez, como moderação: quem recebe os trechos a guarda e não deixa a
     * resposta falhar, como a ModeracaoDaResposta, então ela não conta de novo como falha da fala.
     */
    @Test
    void falhaDaModeracaoContaUmaVezSo() {
        when(provedor.moderar(any())).thenThrow(new FalhaNoProvedorDeIa("moderação fora do ar", null));
        when(provedor.conversar(any(), any())).thenAnswer(chamada -> {
            chamada.<Consumer<String>>getArgument(1).accept("Sou Santos Dumont.");
            return new Geracao<>("Sou Santos Dumont.", "m", Map.of(), new UsoDoModelo(1, 1));
        });

        chamadas.responder(PEDIDO, frase -> {
            try {
                chamadas.moderar(frase);
            } catch (FalhaNoProvedorDeIa guardada) {
                // Como a ModeracaoDaResposta: a resposta segue até o fim, para os metadados.
            }
        });

        assertThat(erros("moderacao", "provedor")).isEqualTo(1);
        assertThat(erros("fala", "provedor")).isZero();
    }

    @Test
    void sugestoesContamAFalhaDoProvedorEARespostaSemConteudo() {
        var pedido = new PedidoDeSugestao("Voo", null, null, null, null);
        when(provedor.sugerirRoteiro(any()))
                .thenThrow(new FalhaNoProvedorDeIa("fora do ar", null))
                .thenReturn(new Geracao<>(null, "m", Map.of(), new UsoDoModelo(1, 1)));
        when(provedor.sugerirQuiz(any()))
                .thenThrow(new FalhaNoProvedorDeIa("fora do ar", null))
                .thenReturn(new Geracao<>(null, "m", Map.of(), new UsoDoModelo(1, 1)));

        for (int vez = 0; vez < 2; vez++) {
            assertThatThrownBy(() -> chamadas.sugerirCenario(pedido)).isInstanceOf(FalhaNoProvedorDeIa.class);
            assertThatThrownBy(() -> chamadas.sugerirQuiz(PEDIDO_DE_QUIZ)).isInstanceOf(FalhaNoProvedorDeIa.class);
        }

        assertThat(erros("sugestao", "provedor")).isEqualTo(1);
        assertThat(erros("sugestao", "sem-roteiro")).isEqualTo(1);
        assertThat(erros("sugestao-de-quiz", "provedor")).isEqualTo(1);
        assertThat(erros("sugestao-de-quiz", "sem-quiz")).isEqualTo(1);
    }

    /** A sugestão desligada não chegou a chamar o provedor: não é erro da IA. */
    @Test
    void sugestaoDesligadaNaoConta() {
        when(provedor.sugerirRoteiro(any())).thenThrow(new SugestaoDesligada());

        assertThatThrownBy(() -> chamadas.sugerirCenario(new PedidoDeSugestao("Voo", null, null, null, null)))
                .isInstanceOf(SugestaoDesligada.class);

        assertThat(metricas.find(ChamadasAoProvedor.ERROS).counters()).allSatisfy(c -> assertThat(c.count()).isZero());
    }

    private double erros(String operacao, String motivo) {
        return metricas.get(ChamadasAoProvedor.ERROS)
                .tags(ChamadasAoProvedor.OPERACAO, operacao, ChamadasAoProvedor.MOTIVO, motivo)
                .counter().count();
    }

    private double falhas(String motivo) {
        return metricas.get(ChamadasAoProvedor.FALHA).tag(ChamadasAoProvedor.MOTIVO, motivo).counter().count();
    }

    private double bloqueios(String tipo) {
        return metricas.get(BloqueioPorPadroes.METRICA).tag(BloqueioPorPadroes.TIPO, tipo).counter().count();
    }

    private static RoteiroSugerido roteiro() {
        return new RoteiroSugerido("O voo do 14-bis", "Santos Dumont", null, null, null, null, null, null, null, 20);
    }

    private List<String> etapas() {
        return observacoes.paradas(ChamadasAoProvedor.OBSERVACAO).stream()
                .map(o -> o.valor(ChamadasAoProvedor.CHAVE))
                .toList();
    }

    private Observada observada(String etapa) {
        return observacoes.paradas(ChamadasAoProvedor.OBSERVACAO).stream()
                .filter(o -> etapa.equals(o.valor(ChamadasAoProvedor.CHAVE)))
                .findFirst()
                .orElseThrow();
    }

    private MetadadosDaResposta gravados() {
        ArgumentCaptor<MetadadosDaResposta> metadados = ArgumentCaptor.forClass(MetadadosDaResposta.class);
        verify(registro).gravar(metadados.capture());
        return metadados.getValue();
    }
}
