package br.ufg.inf.labsimulacoes.sessoes.apresentacao;

import br.ufg.inf.labsimulacoes.acesso.TurmaDaEscola;
import br.ufg.inf.labsimulacoes.acesso.TurmasDaEscola;
import br.ufg.inf.labsimulacoes.cenarios.BibliotecaDeCenarios;
import br.ufg.inf.labsimulacoes.cenarios.CenariosAprovados;
import br.ufg.inf.labsimulacoes.cenarios.VersaoAprovada;
import br.ufg.inf.labsimulacoes.sessoes.aplicacao.AplicacaoDoQuiz;
import br.ufg.inf.labsimulacoes.sessoes.aplicacao.ControlesDaSessao;
import br.ufg.inf.labsimulacoes.sessoes.aplicacao.InicioDeSessao;
import br.ufg.inf.labsimulacoes.sessoes.dominio.CenarioSemVersaoAprovada;
import br.ufg.inf.labsimulacoes.sessoes.dominio.EstadoDaSessao;
import br.ufg.inf.labsimulacoes.sessoes.dominio.NotaDeEngajamento;
import br.ufg.inf.labsimulacoes.sessoes.dominio.NotaDeEngajamentoInvalida;
import br.ufg.inf.labsimulacoes.sessoes.dominio.ParticipacaoDaTurma;
import br.ufg.inf.labsimulacoes.sessoes.dominio.RegistroDoEncerramento;
import br.ufg.inf.labsimulacoes.sessoes.dominio.Sessao;
import br.ufg.inf.labsimulacoes.sessoes.dominio.SessaoForaDoEstado;
import br.ufg.inf.labsimulacoes.sessoes.dominio.SessaoJaEncerrada;
import br.ufg.inf.labsimulacoes.sessoes.dominio.SessaoNaoEncontrada;
import br.ufg.inf.labsimulacoes.sessoes.dominio.StatusDaSessao;
import br.ufg.inf.labsimulacoes.sessoes.dominio.TipoDaSessao;
import br.ufg.inf.labsimulacoes.sessoes.dominio.TurmaComSessaoEmAndamento;
import br.ufg.inf.labsimulacoes.sessoes.dominio.TurmaNaoEncontrada;
import br.ufg.inf.labsimulacoes.sessoes.dominio.VersaoSemQuiz;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.Locale;
import java.util.Optional;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/**
 * Preparação da sessão (RF-14), de simulação ou de controle (RF-30), modo projeção com o painel do professor (RF-15, RF-17) e o resumo
 * depois do encerramento. A pergunta e a resposta do personagem ficam no {@link ConversaController}.
 *
 * <p>Os controles respondem às requisições HTMX com o painel atualizado; reiniciar também limpa a
 * conversa da tela, e encerrar leva ao resumo. Uma recusa vai para a área de avisos, como as da
 * pergunta. Só o professor que iniciou a sessão a vê e controla (RN-10), o que os casos de uso conferem.
 */
@Controller
@RequestMapping("/sessoes")
class SessaoController {

    private static final String PAINEL = "sessoes/painel :: painel";
    private static final int CENARIOS_NA_ESCOLHA = 100;
    private static final DateTimeFormatter DATA = DateTimeFormatter.ofPattern("d 'de' MMMM 'de' yyyy", Locale.of("pt", "BR"))
            .withZone(ZoneId.of("America/Sao_Paulo"));

    private final InicioDeSessao inicio;
    private final ControlesDaSessao controles;
    private final TurmasDaEscola turmas;
    private final BibliotecaDeCenarios biblioteca;
    private final CenariosAprovados aprovados;
    private final AplicacaoDoQuiz quiz;

    SessaoController(
            InicioDeSessao inicio,
            ControlesDaSessao controles,
            TurmasDaEscola turmas,
            BibliotecaDeCenarios biblioteca,
            CenariosAprovados aprovados,
            AplicacaoDoQuiz quiz) {
        this.inicio = inicio;
        this.controles = controles;
        this.turmas = turmas;
        this.biblioteca = biblioteca;
        this.aprovados = aprovados;
        this.quiz = quiz;
    }

    // --------------------------------------------------------------------------------------------
    // Preparação (RF-14)
    // --------------------------------------------------------------------------------------------

    /** @param cenario já marcado, quando o professor vem da biblioteca */
    @GetMapping("/nova")
    String nova(@RequestParam(required = false) Long cenario, @RequestParam(required = false) String tipo, Model modelo) {
        modelo.addAttribute("turmas", turmas.listar());
        modelo.addAttribute("cenarios", biblioteca.listar(0, CENARIOS_NA_ESCOLHA).cenarios());
        modelo.addAttribute("cenarioEscolhido", cenario);
        // RF-30: o convite da página inicial já chega com a aula expositiva marcada.
        modelo.addAttribute("controle", tipoDaSessao(tipo).orElse(TipoDaSessao.SIMULACAO) == TipoDaSessao.CONTROLE);
        return "sessoes/nova";
    }

    /**
     * @param tipo {@code CONTROLE} para a sessão de controle, a aula expositiva com o mesmo quiz (RF-30); sem ele,
     *     a sessão é de simulação, como antes
     */
    @PostMapping
    String iniciar(
            @RequestParam(required = false) Long turma,
            @RequestParam(required = false) Long cenario,
            @RequestParam(required = false) String tipo,
            Model modelo,
            RedirectAttributes mensagens) {
        if (turma == null || cenario == null) {
            mensagens.addFlashAttribute("erro", "Escolha a turma e o cenário para começar.");
            return voltarAPreparacao(cenario, tipoDaSessao(tipo).orElse(TipoDaSessao.SIMULACAO));
        }
        Optional<TipoDaSessao> escolhido = tipoDaSessao(tipo);
        if (escolhido.isEmpty()) {
            mensagens.addFlashAttribute("erro", "Escolha se a aula é uma simulação ou uma aula expositiva.");
            return voltarAPreparacao(cenario, TipoDaSessao.SIMULACAO);
        }
        try {
            Sessao sessao = escolhido.get() == TipoDaSessao.CONTROLE
                    ? inicio.iniciarControle(turma, cenario)
                    : inicio.iniciar(turma, cenario);
            return "redirect:/sessoes/" + sessao.id();
        } catch (VersaoSemQuiz erro) {
            mensagens.addFlashAttribute("erro",
                    "Este cenário ainda não tem quiz. A aula expositiva aplica o mesmo quiz da simulação, "
                            + "para comparar; escolha um cenário com quiz.");
        } catch (TurmaComSessaoEmAndamento erro) {
            mensagens.addFlashAttribute("erro",
                    "Esta turma já tem uma sessão em andamento. Volte a ela em Sessões recentes e encerre-a antes de começar outra.");
        } catch (CenarioSemVersaoAprovada erro) {
            // RN-25: o suspenso também cai aqui, com o rascunho e o arquivado.
            mensagens.addFlashAttribute("erro",
                    "Este cenário não está aprovado agora (pode ter sido suspenso pela curadoria). "
                            + "Escolha outro da biblioteca.");
        } catch (TurmaNaoEncontrada erro) {
            mensagens.addFlashAttribute("erro", "Esta turma não existe mais. Escolha outra.");
        }
        return voltarAPreparacao(cenario, escolhido.get());
    }

    /** A recusa volta à preparação com o cenário e, se era a aula expositiva (RF-30), com ela ainda marcada. */
    private static String voltarAPreparacao(Long cenario, TipoDaSessao tipo) {
        StringBuilder destino = new StringBuilder("redirect:/sessoes/nova");
        char separador = '?';
        if (cenario != null) {
            destino.append(separador).append("cenario=").append(cenario);
            separador = '&';
        }
        if (tipo == TipoDaSessao.CONTROLE) {
            destino.append(separador).append("tipo=CONTROLE");
        }
        return destino.toString();
    }

    // --------------------------------------------------------------------------------------------
    // Modo projeção (RF-15, RF-17)
    // --------------------------------------------------------------------------------------------

    /**
     * Depois do quiz finalizado, o {@link QuizController} manda {@code abrirEncerramento} como flash attribute: a
     * tela abre uma vez com o encerramento (RF-28, RF-29), e um F5 não o mostra de novo na tela projetada.
     */
    @GetMapping("/{id}")
    String projecao(@PathVariable long id, Model modelo) {
        Sessao sessao = controles.sessao(id);
        if (sessao.status() == StatusDaSessao.ENCERRADA) {
            return "redirect:/sessoes/" + id + "/encerrada";
        }
        modelo.addAttribute("tela", tela(sessao, controles.estado(id)));
        modelo.addAttribute("encerramento", TelaDoEncerramento.nova(id));
        if (!modelo.containsAttribute("abrirEncerramento")) {
            modelo.addAttribute("abrirEncerramento", false);
        }
        return "sessoes/projecao";
    }

    /** O painel de novo, depois da resposta: o bloqueio pausa a sessão, e a pergunta conta no limite. */
    @GetMapping("/{id}/painel")
    String painel(@PathVariable long id, Model modelo) {
        return comPainel(id, controles.estado(id), modelo);
    }

    @PostMapping("/{id}/pausar")
    String pausar(@PathVariable long id, Model modelo) {
        return comPainel(id, controles.pausar(id), modelo);
    }

    @PostMapping("/{id}/retomar")
    String retomar(@PathVariable long id, Model modelo) {
        return comPainel(id, controles.retomar(id), modelo);
    }

    /** RN-19: limpa a tela, mas perguntas e respostas continuam no registro da sessão. */
    @PostMapping("/{id}/reiniciar")
    String reiniciar(@PathVariable long id, Model modelo) {
        comPainel(id, controles.reiniciar(id), modelo);
        return "sessoes/painel :: reiniciada";
    }

    /**
     * RF-29, RN-28: o modal manda a participação da turma de 1 a 5, pelo botão "Encerrar sessão", ou a escolha
     * explícita de não registrá-la, pelo "Encerrar sem registrar" ({@code semRegistro=true}), que vale mesmo se
     * uma nota estiver marcada. Sem uma das duas, ou com uma nota fora da escala, o mesmo modal volta com a
     * recusa, e nada é encerrado. Status 200, como na sinalização, para o HTMX trocar o formulário.
     *
     * @param nota o valor marcado, como veio do formulário
     * @param semRegistro {@code "true"} quando a professora escolheu não registrar a participação
     */
    @PostMapping("/{id}/encerrar")
    String encerrar(
            @PathVariable long id,
            @RequestParam(required = false) String nota,
            @RequestParam(required = false) String semRegistro,
            HttpServletResponse resposta,
            Model modelo) {
        controles.sessao(id);
        Optional<ParticipacaoDaTurma> participacao =
                "true".equals(semRegistro) ? Optional.of(ParticipacaoDaTurma.naoRegistrada()) : registrada(nota);
        if (participacao.isEmpty()) {
            modelo.addAttribute("encerramento", TelaDoEncerramento.recusada(id));
            return "sessoes/encerramento :: formulario";
        }
        controles.encerrar(id, participacao.get());
        resposta.setHeader("HX-Redirect", "/sessoes/" + id + "/encerrada");
        return "sessoes/painel :: vazio";
    }

    /**
     * RF-29: o resumo mostra o que ficou gravado no encerramento, sem recalcular. A sessão encerrada antes do
     * RF-29, sem contadores, é refeita do histórico como antes, sem as respostas, que não eram contadas.
     */
    @GetMapping("/{id}/encerrada")
    String encerrada(@PathVariable long id, Model modelo) {
        Sessao sessao = controles.sessao(id);
        if (sessao.status() != StatusDaSessao.ENCERRADA) {
            return "redirect:/sessoes/" + id;
        }
        VersaoAprovada versao = versao(sessao);
        modelo.addAttribute("versao", versao);
        modelo.addAttribute("turma", nomeDaTurma(sessao.turmaId()));
        modelo.addAttribute("controle", sessao.controle());
        modelo.addAttribute("sessaoId", id);
        // RF-28: o quiz pode ser aplicado ou corrigido depois da aula; o resumo diz se já foi registrado.
        modelo.addAttribute("temQuiz", !versao.quiz().isEmpty());
        modelo.addAttribute("presentesDoQuiz", versao.quiz().isEmpty() ? null
                : quiz.quiz(id).resultado().map(resultado -> resultado.presentes()).orElse(null));
        modelo.addAttribute("data", DATA.format(sessao.iniciadaEm()));
        Optional<RegistroDoEncerramento> registro = controles.registroDoEncerramento(id);
        if (registro.isPresent()) {
            RegistroDoEncerramento gravado = registro.get();
            modelo.addAttribute("participacao", gravado.comNota() ? participacao(gravado.nota()) : null);
            modelo.addAttribute("perguntas", gravado.perguntasDaTurma());
            modelo.addAttribute("respostas", gravado.respostasDaIa());
            modelo.addAttribute("duracao", minutos(Duration.ofSeconds(gravado.duracaoEfetivaSeg())));
            modelo.addAttribute("emPausa", minutos(Duration.ofSeconds(gravado.tempoEmPausaSeg())));
        } else {
            EstadoDaSessao estado = controles.estado(id);
            Instant fim = sessao.encerradaEm();
            Duration emPausa = estado.tempoEmPausaAte(fim);
            modelo.addAttribute("participacao", null);
            modelo.addAttribute("perguntas", estado.perguntasDaTurma());
            modelo.addAttribute("respostas", null);
            modelo.addAttribute("duracao", minutos(Duration.between(sessao.iniciadaEm(), fim).minus(emPausa)));
            modelo.addAttribute("emPausa", minutos(emPausa));
        }
        return "sessoes/encerrada";
    }

    /** A nota do formulário; vazio se faltar, não for um número ou estiver fora de 1 a 5. */
    private static Optional<ParticipacaoDaTurma> registrada(String nota) {
        if (nota == null || nota.isBlank()) {
            return Optional.empty();
        }
        try {
            return Optional.of(ParticipacaoDaTurma.registrada(new NotaDeEngajamento(Integer.parseInt(nota.strip()))));
        } catch (NumberFormatException | NotaDeEngajamentoInvalida e) {
            return Optional.empty();
        }
    }

    /** "3 de 5 · Cerca de metade"; o 2 e o 4 vão sem rótulo, como no RN-28. */
    private static String participacao(NotaDeEngajamento nota) {
        return nota.valor() + " de " + NotaDeEngajamento.MAXIMA
                + nota.rotulo().map(rotulo -> " · " + rotulo).orElse("");
    }

    // --------------------------------------------------------------------------------------------
    // Recusas dos controles, na área de avisos da tela
    // --------------------------------------------------------------------------------------------

    @ExceptionHandler(SessaoForaDoEstado.class)
    ModelAndView foraDoEstado(HttpServletResponse resposta) {
        return ConversaController.aviso(resposta, HttpStatus.CONFLICT,
                "A sessão já estava assim. A tela foi atualizada; tente de novo se precisar.");
    }

    @ExceptionHandler(SessaoJaEncerrada.class)
    ModelAndView sessaoEncerrada(HttpServletResponse resposta) {
        return ConversaController.aviso(resposta, HttpStatus.CONFLICT,
                "A sessão foi encerrada. Para continuar o tema, inicie uma nova sessão.");
    }

    @ExceptionHandler(TurmaComSessaoEmAndamento.class)
    ModelAndView turmaOcupada(HttpServletResponse resposta) {
        return ConversaController.aviso(resposta, HttpStatus.CONFLICT,
                "Outra sessão começou nesta turma durante a pausa. Encerre uma delas para continuar.");
    }

    @ExceptionHandler(SessaoNaoEncontrada.class)
    ModelAndView naoEncontrada(HttpServletResponse resposta) {
        return ConversaController.aviso(resposta, HttpStatus.NOT_FOUND, "Sessão não encontrada.");
    }

    // --------------------------------------------------------------------------------------------
    // Apoio
    // --------------------------------------------------------------------------------------------

    private String comPainel(long id, EstadoDaSessao estado, Model modelo) {
        modelo.addAttribute("tela", tela(controles.sessao(id), estado));
        return PAINEL;
    }

    /**
     * Sem o parâmetro, a sessão é de simulação, como antes do RF-30. Um valor desconhecido não vira
     * simulação em silêncio: a sessão cairia no lado errado da comparação (RN-30).
     */
    private static Optional<TipoDaSessao> tipoDaSessao(String tipo) {
        if (tipo == null || tipo.isBlank()) {
            return Optional.of(TipoDaSessao.SIMULACAO);
        }
        return Arrays.stream(TipoDaSessao.values())
                .filter(valor -> valor.name().equalsIgnoreCase(tipo.strip()))
                .findFirst();
    }

    private TelaDaSessao tela(Sessao sessao, EstadoDaSessao estado) {
        return TelaDaSessao.de(sessao, estado, versao(sessao), nomeDaTurma(sessao.turmaId()), Instant.now());
    }

    /** A sessão guarda a versão com que começou (RN-08), que continua legível mesmo se o cenário mudar. */
    private VersaoAprovada versao(Sessao sessao) {
        return aprovados.versaoAprovada(sessao.versaoId())
                .orElseThrow(() -> new IllegalStateException("A sessão " + sessao.id() + " aponta para uma versão não aprovada"));
    }

    private String nomeDaTurma(long turmaId) {
        return turmas.buscar(turmaId).map(TurmaDaEscola::rotulo).orElse("Turma removida");
    }

    private static String minutos(Duration duracao) {
        long total = Math.max(0, duracao.toMinutes());
        return total < 1 ? "menos de 1 min" : total + " min";
    }
}
