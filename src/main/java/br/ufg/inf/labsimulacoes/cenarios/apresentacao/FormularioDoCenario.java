package br.ufg.inf.labsimulacoes.cenarios.apresentacao;

import br.ufg.inf.labsimulacoes.cenarios.dominio.ConteudoDoCenario;
import br.ufg.inf.labsimulacoes.cenarios.dominio.ExigenciaDoQuiz;
import br.ufg.inf.labsimulacoes.cenarios.dominio.PendenciaDoCenario;
import br.ufg.inf.labsimulacoes.cenarios.dominio.QuestaoDoQuiz;
import br.ufg.inf.labsimulacoes.cenarios.dominio.QuizDoCenario;
import br.ufg.inf.labsimulacoes.cenarios.dominio.RoteiroDoCenario;
import br.ufg.inf.labsimulacoes.cenarios.dominio.VinculoCurricular;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.stream.Stream;

/**
 * O que o editor de cenário envia e mostra (RF-06), inclusive o que ainda não passou na validação, para
 * o formulário voltar com o que foi digitado.
 *
 * <p>As listas do roteiro (objetivos, limites, fontes e perguntas) chegam como texto, com um item por
 * linha, como no protótipo. As habilidades chegam como códigos, um por campo.
 *
 * <p>O quiz (RF-27) chega como uma lista de questões, com os campos indexados, como
 * {@code quiz[0].enunciado}, {@code quiz[0].alternativas[2]} e {@code quiz[0].correta}. Uma questão toda em
 * branco é ignorada, para a tela poder mandar uma linha vazia para o autor preencher.
 *
 * <p>{@code quizGravadoNaTela} vem de um campo oculto do editor e diz que ele abriu com um quiz gravado. Assim,
 * o formulário sem nenhuma questão preenchida é o autor apagando o quiz, e não uma aba aberta antes de o quiz
 * existir (como o sugerido pela IA depois), que não deve apagá-lo.
 *
 * <p>A etapa é sempre EF: o catálogo carregado é o do Ensino Fundamental.
 */
record FormularioDoCenario(
        String titulo,
        String personagem,
        String papelDaIa,
        String contexto,
        String objetivos,
        String componente,
        Integer ano,
        List<String> habilidades,
        String limitesDeAssunto,
        String fontes,
        String faixaEtaria,
        Integer duracaoPrevistaMin,
        String perguntasDisparadoras,
        List<QuestaoDoFormulario> quiz,
        Boolean quizGravadoNaTela) {

    static final String ETAPA = "EF";

    /** Onde o editor leva o autor para corrigir o quiz. */
    private static final int ETAPA_DO_QUIZ = 4;
    private static final String CAMPO_DO_QUIZ = "quiz";

    /** Valor inicial do controle de duração, como no protótipo. */
    static final int DURACAO_SUGERIDA_MIN = 20;

    FormularioDoCenario {
        habilidades = habilidades == null ? List.of() : List.copyOf(habilidades);
        // Mutável de propósito: depois do construtor, o binder do Spring grava de novo cada campo indexado
        // (quiz[0].alternativas[1]) na lista, e uma lista imutável derrubaria a requisição.
        quiz = quiz == null ? new ArrayList<>() : new ArrayList<>(quiz.stream().filter(Objects::nonNull).toList());
        quizGravadoNaTela = Boolean.TRUE.equals(quizGravadoNaTela);
    }

    static FormularioDoCenario vazio() {
        return new FormularioDoCenario(
                "", "", "", "", "", "", null, List.of(), "", "", "", DURACAO_SUGERIDA_MIN, "", List.of(), false);
    }

    static FormularioDoCenario de(ConteudoDoCenario conteudo) {
        RoteiroDoCenario roteiro = conteudo.roteiro();
        VinculoCurricular curriculo = conteudo.curriculo();
        return new FormularioDoCenario(
                conteudo.titulo(),
                roteiro.personagem(),
                roteiro.papelDaIa(),
                roteiro.contexto(),
                linhas(roteiro.objetivos()),
                curriculo.componente(),
                curriculo.ano(),
                curriculo.habilidades(),
                linhas(roteiro.limitesDeAssunto()),
                linhas(roteiro.fontes()),
                conteudo.faixaEtaria(),
                conteudo.duracaoPrevistaMin(),
                linhas(roteiro.perguntasDisparadoras()),
                conteudo.quiz().questoes().stream().map(QuestaoDoFormulario::de).toList(),
                conteudo.quiz().temQuestoes());
    }

    /**
     * @throws IllegalArgumentException se faltar o título ou algum valor estiver fora da faixa, com a
     *     mensagem do domínio, que já é escrita para o autor
     */
    ConteudoDoCenario paraConteudo() {
        return semQuiz(titulo).comQuiz(paraQuiz());
    }

    /**
     * As questões que o editor mostra: as do formulário e, se forem menos que o mínimo do RN-26, questões em
     * branco até ele, para o autor preencher mesmo sem JavaScript. Cada uma com as quatro alternativas.
     */
    public List<QuestaoDoFormulario> questoesNaTela() {
        var naTela = new ArrayList<QuestaoDoFormulario>(quiz.stream().map(QuestaoDoFormulario::comQuatroAlternativas).toList());
        while (naTela.size() < QuizDoCenario.MINIMO_DE_QUESTOES) {
            naTela.add(new QuestaoDoFormulario(null, null, null, null).comQuatroAlternativas());
        }
        return naTela;
    }

    /** Se o formulário traz alguma questão do quiz preenchida; a questão toda em branco é ignorada. */
    public boolean trazQuiz() {
        return quiz.stream().anyMatch(questao -> !questao.emBranco());
    }

    /** Quantas questões estão preenchidas, sem contar as em branco que a tela mostra para o autor preencher. */
    public long questoesPreenchidas() {
        return quiz.stream().filter(questao -> !questao.emBranco()).count();
    }

    /**
     * Se o quiz do formulário substitui o gravado: quando traz questões, ou quando o editor abriu com o quiz
     * gravado e o autor apagou todas. Fora isso, o quiz gravado fica, como o que a IA sugeriu depois que a
     * página abriu.
     */
    boolean substituiQuiz() {
        return trazQuiz() || quizGravadoNaTela;
    }

    /**
     * O que ainda falta para ir à curadoria, na ordem das etapas do editor (RN-02, RN-03 e, com a exigência
     * ligada, RN-26). O título entra aqui também, porque o domínio já o exige no rascunho. Uma questão do
     * quiz incompleta entra sempre, porque o rascunho com ela não seria gravado.
     */
    List<ItemPendente> pendencias(ExigenciaDoQuiz exigenciaDoQuiz) {
        var itens = new ArrayList<ItemPendente>();
        boolean semTitulo = titulo == null || titulo.isBlank();
        if (semTitulo) {
            itens.add(new ItemPendente("Título do cenário", 1, "titulo"));
        }
        QuizDoCenario quizConferido = null;
        try {
            quizConferido = paraQuiz();
        } catch (IllegalArgumentException quizInvalido) {
            itens.add(new ItemPendente(quizInvalido.getMessage(), ETAPA_DO_QUIZ, CAMPO_DO_QUIZ));
        }
        try {
            // O título provisório só serve para conferir o resto; nada é gravado aqui.
            ConteudoDoCenario conteudo = semQuiz(semTitulo ? "provisório" : titulo);
            Stream<PendenciaDoCenario> pendencias = quizConferido == null
                    // O erro do quiz já está na lista, e o resto do conteúdo continua conferido.
                    ? conteudo.pendencias(exigenciaDoQuiz).stream().filter(pendencia -> !pendencia.doQuiz())
                    : conteudo.comQuiz(quizConferido).pendencias(exigenciaDoQuiz).stream();
            pendencias.map(ItemPendente::de).forEach(itens::add);
        } catch (IllegalArgumentException valorInvalido) {
            itens.add(new ItemPendente(valorInvalido.getMessage(), 1, "titulo"));
        }
        itens.sort((um, outro) -> Integer.compare(um.etapa(), outro.etapa()));
        return itens;
    }

    private ConteudoDoCenario semQuiz(String tituloUsado) {
        var roteiro = new RoteiroDoCenario(
                personagem,
                papelDaIa,
                contexto,
                itens(objetivos),
                itens(limitesDeAssunto),
                itens(fontes),
                itens(perguntasDisparadoras));
        var curriculo = new VinculoCurricular(componente, ETAPA, ano, habilidades);
        return new ConteudoDoCenario(tituloUsado, roteiro, curriculo, faixaEtaria, duracaoPrevistaMin);
    }

    /** @throws IllegalArgumentException com a mensagem do domínio, se uma questão estiver incompleta */
    private QuizDoCenario paraQuiz() {
        return new QuizDoCenario(quiz.stream()
                .filter(questao -> !questao.emBranco())
                .map(QuestaoDoFormulario::paraDominio)
                .toList());
    }

    private static List<String> itens(String texto) {
        return texto == null ? List.of() : texto.lines().map(String::strip).filter(linha -> !linha.isEmpty()).toList();
    }

    private static String linhas(List<String> itens) {
        return String.join("\n", itens);
    }

    /**
     * Um item que falta, com a etapa do editor e o campo onde ele é preenchido, para a lista levar o
     * autor direto ao lugar certo.
     *
     * @param etapa de 1 a 4, na ordem do editor
     * @param campo id do campo no formulário
     */
    record ItemPendente(String descricao, int etapa, String campo) {

        static ItemPendente de(PendenciaDoCenario pendencia) {
            String descricao = maiuscula(pendencia.descricao());
            return switch (pendencia) {
                case PERSONAGEM -> new ItemPendente(descricao, 1, "personagem");
                case PAPEL_DA_IA -> new ItemPendente(descricao, 1, "papelDaIa");
                case CONTEXTO -> new ItemPendente(descricao, 1, "contexto");
                case OBJETIVO -> new ItemPendente(descricao, 2, "objetivos");
                case COMPONENTE -> new ItemPendente(descricao, 2, "componente");
                case ETAPA, ANO -> new ItemPendente(descricao, 2, "ano");
                case HABILIDADE_BNCC -> new ItemPendente(descricao, 2, "bncc-busca");
                case LIMITES_DE_ASSUNTO -> new ItemPendente(descricao, 3, "limitesDeAssunto");
                case FONTE -> new ItemPendente(descricao, 3, "fontes");
                case FAIXA_ETARIA -> new ItemPendente(descricao, 3, "faixaEtaria");
                case DURACAO_PREVISTA -> new ItemPendente(descricao, 3, "duracaoPrevistaMin");
                case QUIZ, QUIZ_FORA_DAS_HABILIDADES -> new ItemPendente(descricao, ETAPA_DO_QUIZ, CAMPO_DO_QUIZ);
            };
        }

        private static String maiuscula(String texto) {
            return texto.substring(0, 1).toUpperCase(Locale.ROOT) + texto.substring(1);
        }
    }

    /**
     * Uma questão do quiz como o editor manda, inclusive incompleta, para voltar à tela com o que foi
     * digitado.
     *
     * @param alternativas as quatro alternativas, na ordem da tela
     * @param correta posição da alternativa correta, de 0 a 3; nula se o autor não marcou nenhuma
     */
    record QuestaoDoFormulario(String enunciado, String habilidade, List<String> alternativas, Integer correta) {

        QuestaoDoFormulario {
            // Mutável pelo mesmo motivo do quiz. Aceita nulo: a alternativa que não veio vira o aviso do domínio.
            alternativas = alternativas == null ? new ArrayList<>() : new ArrayList<>(alternativas);
        }

        static QuestaoDoFormulario de(QuestaoDoQuiz questao) {
            return new QuestaoDoFormulario(
                    questao.enunciado(), questao.habilidade(), questao.alternativas(), questao.correta());
        }

        /** A mesma questão com as quatro alternativas, em branco as que faltarem, para a tela ter os campos. */
        QuestaoDoFormulario comQuatroAlternativas() {
            var quatro = new ArrayList<String>(alternativas);
            while (quatro.size() < QuestaoDoQuiz.NUMERO_DE_ALTERNATIVAS) {
                quatro.add("");
            }
            return new QuestaoDoFormulario(enunciado, habilidade, quatro, correta);
        }

        boolean emBranco() {
            return vazio(enunciado) && vazio(habilidade) && alternativas.stream().allMatch(QuestaoDoFormulario::vazio);
        }

        /** @throws IllegalArgumentException com a mensagem do domínio, se a questão estiver incompleta */
        QuestaoDoQuiz paraDominio() {
            return new QuestaoDoQuiz(enunciado, habilidade, alternativas, correta == null ? -1 : correta);
        }

        private static boolean vazio(String texto) {
            return texto == null || texto.isBlank();
        }
    }
}
