package br.ufg.inf.labsimulacoes.cenarios.apresentacao;

import br.ufg.inf.labsimulacoes.acesso.UsuarioLogado;
import br.ufg.inf.labsimulacoes.cenarios.CatalogoBncc;
import br.ufg.inf.labsimulacoes.cenarios.ConsultaAoCatalogo;
import br.ufg.inf.labsimulacoes.cenarios.HabilidadeDoCatalogo;
import br.ufg.inf.labsimulacoes.cenarios.aplicacao.AutoriaDeCenarios;
import br.ufg.inf.labsimulacoes.cenarios.aplicacao.EnvioACuradoria;
import br.ufg.inf.labsimulacoes.cenarios.aplicacao.SugestaoDeCenarios;
import br.ufg.inf.labsimulacoes.cenarios.aplicacao.SugestaoDeQuizzes;
import br.ufg.inf.labsimulacoes.cenarios.dominio.Cenario;
import br.ufg.inf.labsimulacoes.cenarios.dominio.CenarioForaDeRascunho;
import br.ufg.inf.labsimulacoes.cenarios.dominio.CenarioIncompleto;
import br.ufg.inf.labsimulacoes.cenarios.dominio.CenarioNaoEncontrado;
import br.ufg.inf.labsimulacoes.cenarios.dominio.ConteudoDoCenario;
import br.ufg.inf.labsimulacoes.cenarios.dominio.ExigenciaDoQuiz;
import br.ufg.inf.labsimulacoes.cenarios.dominio.HabilidadesForaDoCatalogo;
import br.ufg.inf.labsimulacoes.cenarios.dominio.LimiteDeSugestoesAtingido;
import br.ufg.inf.labsimulacoes.cenarios.dominio.PendenciaDoCenario;
import br.ufg.inf.labsimulacoes.cenarios.dominio.QuizDoCenario;
import br.ufg.inf.labsimulacoes.cenarios.dominio.QuizSugeridoInvalido;
import br.ufg.inf.labsimulacoes.cenarios.dominio.StatusDaVersao;
import br.ufg.inf.labsimulacoes.cenarios.dominio.StatusDoCenario;
import br.ufg.inf.labsimulacoes.cenarios.dominio.SugestaoDeQuizNaoPermitida;
import br.ufg.inf.labsimulacoes.cenarios.dominio.VersaoDoCenario;
import br.ufg.inf.labsimulacoes.ia.FalhaNoProvedorDeIa;
import br.ufg.inf.labsimulacoes.ia.SugestaoDesligada;
import br.ufg.inf.labsimulacoes.ia.TextoComDadoPessoal;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/**
 * Criação e edição de cenário pelo autor (RF-06), com busca de habilidades da BNCC (RF-05) e envio à
 * curadoria (RF-08). Também a lista dos cenários do autor, por onde ele volta ao rascunho e lê a
 * devolução do curador (RN-07, RN-37).
 *
 * <p>As rotas /cenarios/** exigem o perfil Professor ou Curador na configuração de segurança, e os
 * casos de uso conferem de novo. Só o autor edita o próprio rascunho.
 *
 * <p>Salvar grava o rascunho, que pode estar incompleto. O formulário sem nenhuma questão mantém o quiz
 * gravado: até a tela do quiz (#53), ele só devolve as questões que carregou, e uma aba aberta antes da
 * sugestão do quiz pela IA o apagaria. Enviar grava e, em seguida, envia à curadoria:
 * se faltar algo, o rascunho fica salvo e a tela mostra o que falta. A lista "Pronto para curadoria?"
 * é atualizada pelo HTMX enquanto o autor digita, sem gravar nada.
 *
 * <p>No cenário novo, "Sugerir com IA" abre o pedido de sugestão (RF-07): tema, componente, ano e
 * habilidades. A IA devolve um cenário novo em Rascunho, marcado "Sugerido por IA", que abre no editor para
 * o autor revisar (RN-04). Uma recusa volta ao editor com o pedido aberto e preenchido.
 *
 * <p>No rascunho sem quiz, "Sugerir quiz com IA" salva o formulário e pede o quiz a partir do rascunho
 * salvo (RF-27), para nada do que foi digitado se perder. O quiz entra marcado para o curador conferir os
 * fatos (RN-04); a tela de cadastro das questões é a da #53.
 */
@Controller
@RequestMapping("/cenarios")
class CenariosController {

    private static final String EDITOR = "cenarios/editor";
    private static final String ENVIAR = "enviar";
    private static final String SUGERIR_QUIZ = "sugerir-quiz";
    private static final int TAMANHO_DA_LISTA = 12;
    private static final int LIMITE_DA_BUSCA = 10;

    /** Código oficial completo, como EF08HI03; o resto da busca procura na descrição. */
    private static final Pattern CODIGO_DA_BNCC = Pattern.compile("[A-Za-z]{2}\\d{2}[A-Za-z]{2,4}\\d{2,3}");

    /** Componentes do Ensino Fundamental, com o nome usado no catálogo (bncc/estrutura.json). */
    static final List<String> COMPONENTES = List.of(
            "Arte", "Ciências", "Educação Física", "Ensino Religioso", "Geografia", "História",
            "Língua Inglesa", "Língua Portuguesa", "Matemática");

    static final List<Integer> ANOS = List.of(1, 2, 3, 4, 5, 6, 7, 8, 9);

    private final AutoriaDeCenarios autoria;
    private final EnvioACuradoria envio;
    private final SugestaoDeCenarios sugestao;
    private final SugestaoDeQuizzes sugestaoDeQuiz;
    private final CatalogoBncc catalogo;
    private final DescricoesDaBncc descricoes;
    private final UsuarioLogado usuarioLogado;
    private final ExigenciaDoQuiz exigenciaDoQuiz;

    CenariosController(
            AutoriaDeCenarios autoria,
            EnvioACuradoria envio,
            SugestaoDeCenarios sugestao,
            SugestaoDeQuizzes sugestaoDeQuiz,
            CatalogoBncc catalogo,
            DescricoesDaBncc descricoes,
            UsuarioLogado usuarioLogado,
            ExigenciaDoQuiz exigenciaDoQuiz) {
        this.autoria = autoria;
        this.envio = envio;
        this.sugestao = sugestao;
        this.sugestaoDeQuiz = sugestaoDeQuiz;
        this.catalogo = catalogo;
        this.descricoes = descricoes;
        this.usuarioLogado = usuarioLogado;
        this.exigenciaDoQuiz = exigenciaDoQuiz;
    }

    // --------------------------------------------------------------------------------------------
    // Meus cenários (RN-37, RN-07)
    // --------------------------------------------------------------------------------------------

    @GetMapping
    String meusCenarios(@RequestParam(defaultValue = "0") int pagina, Model modelo) {
        var trecho = autoria.meusCenarios(Math.max(pagina, 0), TAMANHO_DA_LISTA);
        modelo.addAttribute("cenarios", trecho.itens().stream()
                .map(cenario -> ItemDaLista.naLista(cenario, trecho.ultimaAprovada(cenario)))
                .toList());
        modelo.addAttribute("pagina", Math.max(pagina, 0));
        modelo.addAttribute("temProxima", trecho.temProxima());
        return "cenarios/lista";
    }

    // --------------------------------------------------------------------------------------------
    // Editor (RF-06)
    // --------------------------------------------------------------------------------------------

    /** @param sugerir abre o pedido de sugestão pela IA, que também funciona sem JavaScript */
    @GetMapping("/novo")
    String novo(@RequestParam(defaultValue = "false") boolean sugerir, Model modelo) {
        modelo.addAttribute("abrirSugestao", sugerir);
        return editor(modelo, TelaDoEditor.novo(FormularioDoCenario.vazio()));
    }

    @PostMapping
    String criar(
            @ModelAttribute FormularioDoCenario formulario,
            @RequestParam(defaultValue = "salvar") String acao,
            Model modelo,
            RedirectAttributes mensagens) {
        Cenario criado;
        try {
            criado = autoria.criar(formulario.paraConteudo());
        } catch (IllegalArgumentException | HabilidadesForaDoCatalogo erro) {
            return editor(modelo, TelaDoEditor.novo(formulario).comErro(erro.getMessage()));
        }
        return depoisDeSalvar(criado, acao, mensagens);
    }

    @GetMapping("/{id}/editar")
    String editar(@PathVariable long id, Model modelo, RedirectAttributes mensagens) {
        Cenario cenario;
        try {
            cenario = doAutor(id);
        } catch (CenarioNaoEncontrado erro) {
            mensagens.addFlashAttribute("erro", "Este cenário não existe.");
            return "redirect:/cenarios";
        }
        // O motivo é o status da versão: o cenário aprovado pode ter a versão nova em curadoria (RN-08).
        VersaoDoCenario versao = cenario.versao();
        if (versao.status() != StatusDaVersao.RASCUNHO) {
            mensagens.addFlashAttribute("erro", "A versão " + versao.numero() + " de “"
                    + versao.conteudo().titulo() + "” está "
                    + (versao.status() == StatusDaVersao.EM_CURADORIA ? "em curadoria" : "aprovada")
                    + " e não pode ser editada agora.");
            return "redirect:/cenarios";
        }
        modelo.addAttribute("devolucao", cenario.ultimaDevolucao());
        return editor(modelo, TelaDoEditor.doRascunho(cenario, FormularioDoCenario.de(versao.conteudo())));
    }

    @PostMapping("/{id}")
    String alterar(
            @PathVariable long id,
            @ModelAttribute FormularioDoCenario formulario,
            @RequestParam(defaultValue = "salvar") String acao,
            Model modelo,
            RedirectAttributes mensagens) {
        Cenario alterado;
        try {
            ConteudoDoCenario conteudo = formulario.paraConteudo();
            alterado = formulario.substituiQuiz()
                    ? autoria.alterarRascunho(id, conteudo)
                    : autoria.alterarRascunhoMantendoQuiz(id, conteudo);
        } catch (IllegalArgumentException | HabilidadesForaDoCatalogo erro) {
            // As marcas da IA vêm do que está gravado: o formulário não as traz (RN-04).
            return editor(modelo, TelaDoEditor.doRascunho(autoria.buscar(id), formulario).comErro(erro.getMessage()));
        } catch (CenarioForaDeRascunho erro) {
            mensagens.addFlashAttribute("erro", "Este cenário já saiu do rascunho e não pode mais ser editado.");
            return "redirect:/cenarios";
        } catch (CenarioNaoEncontrado erro) {
            mensagens.addFlashAttribute("erro", "Este cenário não existe.");
            return "redirect:/cenarios";
        }
        return depoisDeSalvar(alterado, acao, mensagens);
    }

    // --------------------------------------------------------------------------------------------
    // Sugestão pela IA (RF-07)
    // --------------------------------------------------------------------------------------------

    /**
     * Pede à IA um cenário novo. A geração leva alguns segundos; o rascunho sugerido abre no editor com
     * a marca "Sugerido por IA" (RN-04), para o autor revisar antes de enviar à curadoria. Se o quiz ficou de
     * fora (RF-27), a mensagem diz, para o autor pedi-lo pelo editor.
     */
    @PostMapping("/sugestao")
    String sugerir(@ModelAttribute("sugestao") FormularioDaSugestao pedido, Model modelo, RedirectAttributes mensagens) {
        String recusa;
        try {
            Cenario sugerido = sugestao.sugerir(pedido.paraPedido());
            mensagens.addFlashAttribute("sucesso", sugerido.versao().conteudo().quiz().temQuestoes()
                    ? "Rascunho sugerido pela IA. Revise tudo, principalmente os fatos, antes de enviar à curadoria."
                    : "Rascunho sugerido pela IA, mas sem o quiz, que a IA não conseguiu montar agora: peça o quiz"
                            + " na etapa 4. Revise tudo, principalmente os fatos, antes de enviar à curadoria.");
            return "redirect:/cenarios/" + sugerido.id() + "/editar";
        } catch (IllegalArgumentException | HabilidadesForaDoCatalogo | LimiteDeSugestoesAtingido erro) {
            recusa = erro.getMessage();
        } catch (TextoComDadoPessoal erro) {
            // RN-13: o tema não volta à tela, para o dado não ser repetido; o resto do pedido continua.
            recusa = erro.aviso("O tema");
            modelo.addAttribute("sugestao",
                    new FormularioDaSugestao(null, pedido.componente(), pedido.ano(), pedido.habilidades()));
        } catch (FalhaNoProvedorDeIa erro) {
            recusa = "A IA não conseguiu montar a sugestão agora. Tente de novo em instantes.";
        } catch (SugestaoDesligada erro) {
            recusa = "A sugestão pela IA não está disponível neste ambiente. Crie o cenário pelo editor.";
        }
        modelo.addAttribute("abrirSugestao", true);
        modelo.addAttribute("erroDaSugestao", recusa);
        return editor(modelo, TelaDoEditor.novo(FormularioDoCenario.vazio()));
    }

    /**
     * Pede à IA o quiz do rascunho que acabou de ser salvo (RF-27). O quiz sugerido entra no rascunho,
     * marcado para o curador conferir os fatos (RN-04), e o editor abre de novo com o resultado.
     */
    private String sugerirQuiz(long id, RedirectAttributes mensagens) {
        try {
            QuizDoCenario quiz = sugestaoDeQuiz.sugerir(id).versao().conteudo().quiz();
            mensagens.addFlashAttribute("sucesso", "A IA sugeriu um quiz com " + quiz.questoes().size()
                    + " questões. Revise as questões e confira os fatos com as fontes antes de enviar à curadoria.");
        } catch (SugestaoDeQuizNaoPermitida | LimiteDeSugestoesAtingido erro) {
            mensagens.addFlashAttribute("erro", erro.getMessage());
        } catch (TextoComDadoPessoal erro) {
            mensagens.addFlashAttribute("erro", erro.aviso("O rascunho"));
        } catch (QuizSugeridoInvalido erro) {
            mensagens.addFlashAttribute("erro", "A IA não montou questões suficientes no formato do quiz."
                    + " Tente de novo em instantes.");
        } catch (FalhaNoProvedorDeIa erro) {
            mensagens.addFlashAttribute("erro", "A IA não conseguiu montar o quiz agora. Tente de novo em instantes.");
        } catch (SugestaoDesligada erro) {
            mensagens.addFlashAttribute("erro", "A sugestão pela IA não está disponível neste ambiente.");
        } catch (CenarioForaDeRascunho erro) {
            mensagens.addFlashAttribute("erro", "Este cenário já saiu do rascunho e não pode mais ser editado.");
            return "redirect:/cenarios";
        } catch (CenarioNaoEncontrado erro) {
            mensagens.addFlashAttribute("erro", "Este cenário não existe.");
            return "redirect:/cenarios";
        }
        return "redirect:/cenarios/" + id + "/editar";
    }

    /** Só existe logo depois de um envio; aberta direto, volta à lista. */
    @GetMapping("/enviado")
    String enviado(Model modelo) {
        return modelo.containsAttribute("enviado") ? "cenarios/enviado" : "redirect:/cenarios";
    }

    // --------------------------------------------------------------------------------------------
    // Fragmentos do HTMX
    // --------------------------------------------------------------------------------------------

    /**
     * "Pronto para curadoria?" com o que está no formulário, sem gravar. O HTMX chama a cada alteração,
     * para o autor ver na hora o que falta (RN-02, RN-03).
     */
    @PostMapping("/pendencias")
    String pendencias(@ModelAttribute FormularioDoCenario formulario, Model modelo) {
        modelo.addAttribute("pendencias", formulario.pendencias(exigenciaDoQuiz));
        return "cenarios/fragmentos :: requisitos";
    }

    /**
     * Busca de habilidades da BNCC (RF-05). Um código completo procura o código; o resto procura na
     * descrição. Componente e ano escolhidos no editor restringem o resultado.
     */
    @GetMapping("/bncc")
    String buscarNaBncc(
            @RequestParam(name = "bncc-busca", required = false) String busca,
            @RequestParam(required = false) String componente,
            @RequestParam(required = false) Integer ano,
            Model modelo) {
        String termo = busca == null ? "" : busca.strip();
        boolean semFiltro = termo.isEmpty() && vazio(componente) && ano == null;
        List<HabilidadeDoCatalogo> encontradas = semFiltro ? List.of() : catalogo.buscar(consulta(termo, componente, ano));
        modelo.addAttribute("buscou", !semFiltro);
        modelo.addAttribute("encontradas", encontradas);
        return "cenarios/fragmentos :: resultadosDaBncc";
    }

    // --------------------------------------------------------------------------------------------
    // Apoio
    // --------------------------------------------------------------------------------------------

    private Cenario doAutor(long id) {
        Cenario cenario = autoria.buscar(id);
        if (!cenario.temAutor(usuarioLogado.id())) {
            // O curador pode ver o cenário de outro autor, mas não editá-lo (Figura 3 dos requisitos).
            throw new AccessDeniedException("Só o autor edita o rascunho do cenário");
        }
        return cenario;
    }

    private String depoisDeSalvar(Cenario cenario, String acao, RedirectAttributes mensagens) {
        if (SUGERIR_QUIZ.equals(acao)) {
            return sugerirQuiz(cenario.id(), mensagens);
        }
        if (!ENVIAR.equals(acao)) {
            mensagens.addFlashAttribute("sucesso", "Rascunho salvo.");
            return "redirect:/cenarios/" + cenario.id() + "/editar";
        }
        try {
            Cenario enviado = envio.enviar(cenario.id());
            mensagens.addFlashAttribute("enviado", ItemDaLista.de(enviado));
            return "redirect:/cenarios/enviado";
        } catch (CenarioIncompleto incompleto) {
            mensagens.addFlashAttribute("erro", "O rascunho foi salvo, mas ainda não pode ir à curadoria. Falta: "
                    + incompleto.pendencias().stream()
                            .map(PendenciaDoCenario::descricao)
                            .collect(Collectors.joining(", "))
                    + ".");
            return "redirect:/cenarios/" + cenario.id() + "/editar";
        }
    }

    private String editor(Model modelo, TelaDoEditor tela) {
        FormularioDoCenario formulario = tela.formulario();
        modelo.addAttribute("id", tela.id());
        modelo.addAttribute("sugeridoPorIa", tela.sugeridoPorIa());
        modelo.addAttribute("quizSugeridoPorIa", tela.quizSugeridoPorIa());
        // O pedido de sugestão só existe no cenário novo; volta preenchido quando foi recusado.
        if (tela.id() == null) {
            if (!modelo.containsAttribute("sugestao")) {
                modelo.addAttribute("sugestao", FormularioDaSugestao.vazio());
            }
            var pedido = (FormularioDaSugestao) modelo.getAttribute("sugestao");
            modelo.addAttribute("habilidadesDaSugestao", descricoes.de(pedido.habilidades()));
        }
        modelo.addAttribute("formulario", formulario);
        modelo.addAttribute("habilidadesEscolhidas", descricoes.de(formulario.habilidades()));
        modelo.addAttribute("pendencias", formulario.pendencias(exigenciaDoQuiz));
        modelo.addAttribute("componentes", COMPONENTES);
        modelo.addAttribute("anos", ANOS);
        modelo.addAttribute("duracaoMinima", ConteudoDoCenario.DURACAO_MINIMA_MIN);
        modelo.addAttribute("duracaoMaxima", ConteudoDoCenario.DURACAO_MAXIMA_MIN);
        if (tela.erro() != null) {
            modelo.addAttribute("erro", tela.erro());
        }
        return EDITOR;
    }

    /**
     * O que o editor mostra junto com o formulário: o cenário, o erro da última gravação e as marcas da IA
     * (RN-04). As marcas vêm do que está gravado, porque o formulário não as traz.
     *
     * @param id vazio no cenário novo, que ainda não foi gravado
     * @param sugeridoPorIa mostra a marca "Sugerido por IA" no título
     * @param quizSugeridoPorIa mostra o aviso do quiz sugerido, que tem marca própria, também num cenário criado do
     *     zero
     */
    private record TelaDoEditor(
            Long id, FormularioDoCenario formulario, String erro, boolean sugeridoPorIa, boolean quizSugeridoPorIa) {

        /** O cenário novo, sem marca da IA: a sugestão gravada abre pelo rascunho. */
        static TelaDoEditor novo(FormularioDoCenario formulario) {
            return new TelaDoEditor(null, formulario, null, false, false);
        }

        /** O rascunho gravado, com as marcas dele, e o formulário a mostrar, que pode ter o que foi digitado. */
        static TelaDoEditor doRascunho(Cenario gravado, FormularioDoCenario formulario) {
            return new TelaDoEditor(gravado.id(), formulario, null, gravado.sugeridoPorIa(),
                    gravado.versao().conteudo().quiz().sugeridoPorIa());
        }

        TelaDoEditor comErro(String erro) {
            return new TelaDoEditor(id, formulario, erro, sugeridoPorIa, quizSugeridoPorIa);
        }
    }

    private static ConsultaAoCatalogo consulta(String termo, String componente, Integer ano) {
        var consulta = ConsultaAoCatalogo.todas()
                .comEtapa(FormularioDoCenario.ETAPA)
                .comAno(ano)
                .comComponente(vazio(componente) ? null : componente)
                .comLimite(LIMITE_DA_BUSCA);
        if (termo.isEmpty()) {
            return consulta;
        }
        return CODIGO_DA_BNCC.matcher(termo).matches() ? consulta.comCodigo(termo) : consulta.comDescricao(termo);
    }

    private static boolean vazio(String texto) {
        return texto == null || texto.isBlank();
    }

    /**
     * Um cenário na lista do autor, no acervo, na fila do curador e na confirmação do envio.
     *
     * @param devolucao o comentário da curadoria, se a versão mais recente foi devolvida (RN-07)
     * @param editavel se a versão mais recente está em rascunho. Olha a versão, e não o cenário, porque a
     *     versão nova de um cenário aprovado fica em rascunho com o cenário ainda Aprovado (RN-08)
     * @param aviso o que dizer sobre a outra versão, quando o cenário aprovado tem uma versão nova:
     *     nas listas, a versão nova; na fila do curador, a versão que continua em sala
     * @param sugeridoPorIa a marca do cenário sugerido pela IA (RN-04), que continua nas versões novas
     */
    record ItemDaLista(
            long id,
            String titulo,
            String personagem,
            String componente,
            Integer ano,
            List<String> habilidades,
            StatusDoCenario status,
            String devolucao,
            boolean editavel,
            String aviso,
            boolean sugeridoPorIa) {

        /** A versão mais recente, como na confirmação do envio, que mostra o que acabou de ir à curadoria. */
        static ItemDaLista de(Cenario cenario) {
            return com(cenario, cenario.versao(), null);
        }

        /**
         * Nas listas do autor e do acervo, a última versão aprovada, que é a que vale (RN-08), e um aviso
         * da versão nova, se houver.
         */
        static ItemDaLista naLista(Cenario cenario, Optional<VersaoDoCenario> ultimaAprovada) {
            VersaoDoCenario nova = cenario.versao();
            return ultimaAprovada
                    .map(aprovada -> com(cenario, aprovada, "Versão " + nova.numero() + " "
                            + situacao(nova, cenario.ultimaDevolucao() != null)
                            + "; a versão " + aprovada.numero() + " continua valendo."))
                    .orElseGet(() -> de(cenario));
        }

        private static String situacao(VersaoDoCenario versao, boolean devolvida) {
            if (versao.status() == StatusDaVersao.EM_CURADORIA) {
                return "em curadoria";
            }
            return devolvida ? "devolvida pela curadoria" : "em rascunho";
        }

        /**
         * Na fila do curador, a versão nova, que é a que está em revisão, com o aviso de que o cenário já
         * tem uma versão aprovada.
         */
        static ItemDaLista naFila(Cenario cenario, Optional<VersaoDoCenario> ultimaAprovada) {
            return com(cenario, cenario.versao(), ultimaAprovada
                    .map(aprovada -> "Versão nova de um cenário " + rotulo(cenario.status()).toLowerCase(Locale.ROOT)
                            + ": a versão " + aprovada.numero() + " é a "
                            + (cenario.status() == StatusDoCenario.APROVADO ? "que está em sala." : "última aprovada."))
                    .orElse(null));
        }

        private static ItemDaLista com(Cenario cenario, VersaoDoCenario exibida, String aviso) {
            var conteudo = exibida.conteudo();
            boolean emRascunho = cenario.versao().status() == StatusDaVersao.RASCUNHO;
            boolean devolvido = emRascunho && cenario.ultimaDevolucao() != null;
            return new ItemDaLista(
                    cenario.id(),
                    conteudo.titulo(),
                    conteudo.roteiro().personagem(),
                    conteudo.curriculo().componente(),
                    conteudo.curriculo().ano(),
                    conteudo.curriculo().habilidades(),
                    cenario.status(),
                    devolvido ? cenario.ultimaDevolucao().comentario() : null,
                    emRascunho,
                    aviso,
                    cenario.sugeridoPorIa());
        }

        /** O selo é o do cenário; a devolução de uma versão nova aparece no aviso, e não no selo. */
        public String rotuloDoStatus() {
            return devolvidoSemVersaoAprovada() ? "Devolvido" : rotulo(status);
        }

        private boolean devolvidoSemVersaoAprovada() {
            return devolucao != null && status == StatusDoCenario.RASCUNHO;
        }

        /** Classe do selo, nas cores do protótipo. */
        public String classeDoStatus() {
            if (devolvidoSemVersaoAprovada()) {
                return "badge-danger";
            }
            return switch (status) {
                case RASCUNHO, EM_CURADORIA -> "badge-pending";
                case APROVADO -> "badge-positive";
                case SUSPENSO -> "badge-danger";
                case ARQUIVADO -> "badge-neutral";
            };
        }

        /** Ícone do selo, como no protótipo. */
        public String iconeDoStatus() {
            if (devolvidoSemVersaoAprovada()) {
                return "!";
            }
            return switch (status) {
                case RASCUNHO -> "•";
                case EM_CURADORIA -> "◷";
                case APROVADO -> "✓";
                case SUSPENSO -> "!";
                case ARQUIVADO -> "×";
            };
        }

        static String rotulo(StatusDoCenario status) {
            return switch (status) {
                case RASCUNHO -> "Rascunho";
                case EM_CURADORIA -> "Em curadoria";
                case APROVADO -> "Aprovado";
                case SUSPENSO -> "Suspenso";
                case ARQUIVADO -> "Arquivado";
            };
        }
    }
}
