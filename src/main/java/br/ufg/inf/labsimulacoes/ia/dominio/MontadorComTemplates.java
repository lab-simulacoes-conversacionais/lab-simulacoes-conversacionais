package br.ufg.inf.labsimulacoes.ia.dominio;

import br.ufg.inf.labsimulacoes.ia.CenarioDaConversa;
import br.ufg.inf.labsimulacoes.ia.MensagemDaConversa;
import br.ufg.inf.labsimulacoes.ia.PedidoDeFala;
import br.ufg.inf.labsimulacoes.ia.PedidoDeQuiz;
import br.ufg.inf.labsimulacoes.ia.PedidoDeSugestao;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Montador com os templates versionados (RNF-11), sem nada do provedor (RNF-02).
 *
 * <p>A mensagem de sistema é só o template preenchido com os dados da versão do cenário. Depois dela
 * vêm o histórico, cada fala com o próprio papel, e por último a pergunta da turma, numa mensagem de
 * usuário separada. Nada do que a turma digita entra nas instruções; os dados do cenário entram porque
 * passaram pela curadoria (RNF-09).
 *
 * <p>Enquanto o personagem ainda não falou, no início da sessão ou depois de reiniciar, a seção
 * {@code abertura} entra nas instruções, para a primeira fala apresentar o personagem como simulação
 * (RN-14). Perguntas da turma sem resposta no histórico, porque o provedor falhou ou a resposta foi
 * bloqueada, não contam como fala do personagem.
 *
 * <p>A sugestão de cenário e a de quiz usam templates sem marcadores: o pedido vai inteiro na mensagem de
 * usuário. No quiz, o rascunho do cenário ainda não passou pela curadoria, então também não entra nas
 * instruções (RNF-09).
 */
public final class MontadorComTemplates implements MontadorDePrompt {

    public static final String SECAO_INSTRUCOES = "instrucoes";
    public static final String SECAO_ABERTURA = "abertura";

    /** Marcadores que o template do personagem pode usar. */
    static final List<String> MARCADORES_DO_PERSONAGEM = List.of(
            "titulo", "personagem", "papel_da_ia", "contexto", "objetivos", "limites_de_assunto", "fontes",
            "componente", "ano", "habilidades", "faixa_etaria");

    private final TemplateDePrompt personagem;
    private final TemplateDePrompt sugestao;
    private final TemplateDePrompt quiz;

    /**
     * Confere os templates na criação, para um marcador desconhecido ou uma seção ausente impedirem a
     * aplicação de subir em vez de falhar em sala.
     *
     * @throws IllegalStateException se um template não servir
     */
    public MontadorComTemplates(TemplateDePrompt personagem, TemplateDePrompt sugestao, TemplateDePrompt quiz) {
        if (personagem == null || sugestao == null || quiz == null) {
            throw new IllegalArgumentException("Os templates do personagem, da sugestão e do quiz são obrigatórios");
        }
        this.personagem = personagem;
        this.sugestao = sugestao;
        this.quiz = quiz;
        Map<String, String> qualquerValor = new LinkedHashMap<>();
        MARCADORES_DO_PERSONAGEM.forEach(nome -> qualquerValor.put(nome, ""));
        preencher(personagem, SECAO_INSTRUCOES, qualquerValor);
        preencher(personagem, SECAO_ABERTURA, qualquerValor);
        preencher(sugestao, SECAO_INSTRUCOES, Map.of());
        preencher(quiz, SECAO_INSTRUCOES, Map.of());
    }

    /**
     * @throws IllegalArgumentException se faltar ao cenário um campo que o template usa
     */
    @Override
    public PromptMontado daFala(PedidoDeFala pedido) {
        Map<String, String> valores = valoresDo(pedido.cenario());
        String instrucoes = preencher(personagem, SECAO_INSTRUCOES, valores);
        if (personagemAindaNaoFalou(pedido.historico())) {
            instrucoes = instrucoes + "\n\n" + preencher(personagem, SECAO_ABERTURA, valores);
        }

        List<MensagemDoPrompt> mensagens = new ArrayList<>();
        for (MensagemDaConversa mensagem : pedido.historico()) {
            mensagens.add(switch (mensagem.autor()) {
                case TURMA -> MensagemDoPrompt.doUsuario(mensagem.texto());
                case PERSONAGEM -> MensagemDoPrompt.doAssistente(mensagem.texto());
            });
        }
        mensagens.add(MensagemDoPrompt.doUsuario(pedido.pergunta()));
        return new PromptMontado(personagem.versao(), instrucoes, mensagens);
    }

    @Override
    public PromptMontado daSugestao(PedidoDeSugestao pedido) {
        StringBuilder texto = new StringBuilder("Tema: ").append(pedido.tema());
        linha(texto, "Componente curricular", pedido.componente());
        linha(texto, "Etapa", pedido.etapa());
        linha(texto, "Ano", pedido.ano() == null ? null : pedido.ano() + "º ano");
        linha(texto, "Habilidades BNCC", pedido.habilidades().isEmpty() ? null : String.join(", ", pedido.habilidades()));
        return new PromptMontado(sugestao.versao(), preencher(sugestao, SECAO_INSTRUCOES, Map.of()),
                List.of(MensagemDoPrompt.doUsuario(texto.toString())));
    }

    @Override
    public PromptMontado doQuiz(PedidoDeQuiz pedido) {
        StringBuilder texto = new StringBuilder("Cenário: ").append(pedido.titulo());
        linha(texto, "Personagem", pedido.personagem());
        linha(texto, "Contexto", pedido.contexto());
        linha(texto, "Componente curricular", pedido.componente());
        linha(texto, "Ano", pedido.ano() == null ? null : pedido.ano() + "º ano");
        linha(texto, "Habilidades BNCC", String.join(", ", pedido.habilidades()));
        lista(texto, "Objetivos de aprendizagem", pedido.objetivos());
        lista(texto, "Fontes de referência", pedido.fontes());
        return new PromptMontado(quiz.versao(), preencher(quiz, SECAO_INSTRUCOES, Map.of()),
                List.of(MensagemDoPrompt.doUsuario(texto.toString())));
    }

    private static boolean personagemAindaNaoFalou(List<MensagemDaConversa> historico) {
        return historico.stream().noneMatch(mensagem -> mensagem.autor() == MensagemDaConversa.Autor.PERSONAGEM);
    }

    private static String preencher(TemplateDePrompt template, String secao, Map<String, String> valores) {
        return PreenchimentoDeTemplate.preencher(
                "template " + template.versao() + ", seção " + secao, template.secao(secao), valores);
    }

    /** RN-02 e RN-03: num cenário aprovado, todos estes campos existem. */
    private Map<String, String> valoresDo(CenarioDaConversa cenario) {
        Map<String, String> valores = new LinkedHashMap<>();
        valores.put("titulo", cenario.titulo());
        valores.put("personagem", cenario.personagem());
        valores.put("papel_da_ia", exigir(cenario.papelDaIa(), "papel da IA"));
        valores.put("contexto", exigir(cenario.contexto(), "contexto"));
        valores.put("objetivos", itens(cenario.objetivos(), "objetivos"));
        valores.put("limites_de_assunto", itens(cenario.limitesDeAssunto(), "limites de assunto"));
        valores.put("fontes", itens(cenario.fontes(), "fontes"));
        valores.put("componente", exigir(cenario.componente(), "componente"));
        valores.put("ano", exigir(cenario.ano() == null ? null : cenario.ano().toString(), "ano"));
        valores.put("habilidades", String.join(", ", exigirItens(cenario.habilidades(), "habilidades")));
        valores.put("faixa_etaria", exigir(cenario.faixaEtaria(), "faixa etária"));
        return valores;
    }

    private String exigir(String valor, String campo) {
        if (valor == null) {
            throw campoAusente(campo);
        }
        return valor;
    }

    private List<String> exigirItens(List<String> itens, String campo) {
        if (itens.isEmpty()) {
            throw campoAusente(campo);
        }
        return itens;
    }

    private IllegalArgumentException campoAusente(String campo) {
        return new IllegalArgumentException("O cenário da conversa está sem o campo " + campo
                + ", exigido pelo template " + personagem.versao());
    }

    private String itens(List<String> itens, String campo) {
        return String.join("\n", exigirItens(itens, campo).stream().map(item -> "- " + item).toList());
    }

    private static void lista(StringBuilder texto, String rotulo, List<String> itens) {
        if (!itens.isEmpty()) {
            texto.append('\n').append(rotulo).append(':');
            itens.forEach(item -> texto.append("\n- ").append(item));
        }
    }

    private static void linha(StringBuilder texto, String rotulo, String valor) {
        if (valor != null) {
            texto.append('\n').append(rotulo).append(": ").append(valor);
        }
    }
}
