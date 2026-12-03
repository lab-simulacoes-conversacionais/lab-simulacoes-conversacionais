package br.ufg.inf.labsimulacoes.sessoes.apresentacao;

import br.ufg.inf.labsimulacoes.acesso.TurmaDaEscola;
import br.ufg.inf.labsimulacoes.acesso.TurmasDaEscola;
import br.ufg.inf.labsimulacoes.cenarios.CenariosAprovados;
import br.ufg.inf.labsimulacoes.cenarios.VersaoAprovada;
import br.ufg.inf.labsimulacoes.sessoes.aplicacao.AplicacaoDoQuiz;
import br.ufg.inf.labsimulacoes.sessoes.aplicacao.ControlesDaSessao;
import br.ufg.inf.labsimulacoes.sessoes.aplicacao.QuizDaSessao;
import br.ufg.inf.labsimulacoes.sessoes.dominio.QuizIndisponivel;
import br.ufg.inf.labsimulacoes.sessoes.dominio.RespostasAlemDosPresentes;
import br.ufg.inf.labsimulacoes.sessoes.dominio.RespostasDaQuestao;
import br.ufg.inf.labsimulacoes.sessoes.dominio.ResultadoDoQuiz;
import br.ufg.inf.labsimulacoes.sessoes.dominio.Sessao;
import br.ufg.inf.labsimulacoes.sessoes.dominio.SessaoNaoEncontrada;
import br.ufg.inf.labsimulacoes.sessoes.dominio.StatusDaSessao;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/**
 * Tela do quiz em sala (RF-28), como no protótipo: a questão projetada para a turma e, no painel, os presentes e
 * a contagem por alternativa. O formulário manda tudo de uma vez ao finalizar: {@code presentes} e, para cada
 * questão {@code n}, quatro campos {@code q<n>} com a contagem das alternativas, na ordem projetada.
 *
 * <p>A questão com as quatro contagens em zero fica de fora, como não aplicada. A soma de uma questão não passa
 * dos presentes (RN-27): a tela já avisa, e o servidor recusa de novo, apontando a questão. Só o professor que
 * conduz a sessão chega aqui (RN-10), o que os casos de uso conferem.
 */
@Controller
@RequestMapping("/sessoes/{id}/quiz")
class QuizController {

    private static final String TELA = "sessoes/quiz";

    private final AplicacaoDoQuiz aplicacao;
    private final ControlesDaSessao controles;
    private final CenariosAprovados aprovados;
    private final TurmasDaEscola turmas;

    QuizController(
            AplicacaoDoQuiz aplicacao, ControlesDaSessao controles, CenariosAprovados aprovados, TurmasDaEscola turmas) {
        this.aplicacao = aplicacao;
        this.controles = controles;
        this.aprovados = aprovados;
        this.turmas = turmas;
    }

    @GetMapping
    String quiz(@PathVariable long id, Model modelo, RedirectAttributes mensagens) {
        try {
            modelo.addAttribute("quiz", tela(id, aplicacao.quiz(id)));
            return TELA;
        } catch (QuizIndisponivel erro) {
            return semQuiz(id, mensagens);
        }
    }

    @PostMapping
    String registrar(
            @PathVariable long id,
            @RequestParam MultiValueMap<String, String> campos,
            Model modelo,
            RedirectAttributes mensagens) {
        TelaDoQuiz tela;
        try {
            tela = tela(id, aplicacao.quiz(id));
        } catch (QuizIndisponivel erro) {
            return semQuiz(id, mensagens);
        }
        Integer presentes = inteiro(campos.getFirst("presentes"));
        List<List<Integer>> digitadas = new ArrayList<>();
        int questaoInvalida = 0;
        for (int numero = 1; numero <= tela.questoes().size(); numero++) {
            List<Integer> contagem = contagem(campos.get("q" + numero));
            if (contagem == null) {
                questaoInvalida = questaoInvalida == 0 ? numero : questaoInvalida;
                contagem = TelaDoQuiz.zeros();
            }
            digitadas.add(contagem);
        }
        if (presentes == null || presentes < 1) {
            return recusa(modelo, tela.recusada(digitadas, presentes, 1,
                    "Informe quantos estudantes estavam presentes."));
        }
        if (questaoInvalida > 0) {
            return recusa(modelo, tela.recusada(digitadas, presentes, questaoInvalida,
                    "Use só números inteiros, de 0 para cima, na contagem da questão " + questaoInvalida + "."));
        }
        List<RespostasDaQuestao> aplicadas = new ArrayList<>();
        for (int indice = 0; indice < digitadas.size(); indice++) {
            if (digitadas.get(indice).stream().anyMatch(valor -> valor > 0)) {
                aplicadas.add(new RespostasDaQuestao(indice + 1, digitadas.get(indice)));
            }
        }
        if (aplicadas.isEmpty()) {
            return recusa(modelo, tela.recusada(digitadas, presentes, 1,
                    "Registre a contagem de ao menos uma questão."));
        }
        try {
            aplicacao.registrar(id, new ResultadoDoQuiz(presentes, aplicadas));
        } catch (RespostasAlemDosPresentes erro) {
            return recusa(modelo, tela.recusada(digitadas, presentes, erro.questao(),
                    "A soma da questão " + erro.questao() + " não pode ultrapassar o número de presentes."));
        }
        mensagens.addFlashAttribute("quizRegistrado", true);
        if (tela.encerrada()) {
            return "redirect:/sessoes/" + id + "/encerrada";
        }
        // Como no protótipo, o quiz termina no encerramento, que pede a participação da turma (RF-29). Vai como
        // flash, e não na URL, para um F5 na projeção não abrir o encerramento de novo.
        mensagens.addFlashAttribute("abrirEncerramento", true);
        return "redirect:/sessoes/" + id;
    }

    @ExceptionHandler(SessaoNaoEncontrada.class)
    void naoEncontrada(HttpServletResponse resposta) throws IOException {
        resposta.sendError(HttpStatus.NOT_FOUND.value(), "Sessão não encontrada.");
    }

    private TelaDoQuiz tela(long id, QuizDaSessao quiz) {
        Sessao sessao = controles.sessao(id);
        VersaoAprovada versao = aprovados.versaoAprovada(sessao.versaoId())
                .orElseThrow(() -> new IllegalStateException("A sessão " + id + " aponta para uma versão não aprovada"));
        String turma = turmas.buscar(sessao.turmaId()).map(TurmaDaEscola::rotulo).orElse("Turma removida");
        return TelaDoQuiz.de(sessao, versao, turma, quiz);
    }

    /** A versão aprovada antes da E4 não tem quiz (RN-08): volta à sessão com o motivo. */
    private String semQuiz(long id, RedirectAttributes mensagens) {
        mensagens.addFlashAttribute("erroDoQuiz",
                "Este cenário foi aprovado sem quiz. O quiz entra na próxima versão, depois da curadoria.");
        return controles.sessao(id).status() == StatusDaSessao.ENCERRADA
                ? "redirect:/sessoes/" + id + "/encerrada"
                : "redirect:/sessoes/" + id;
    }

    private static String recusa(Model modelo, TelaDoQuiz tela) {
        modelo.addAttribute("quiz", tela);
        return TELA;
    }

    /** As quatro contagens da questão; nulo se faltar alguma ou se uma não for inteiro de 0 para cima. */
    private static List<Integer> contagem(List<String> valores) {
        if (valores == null || valores.size() != RespostasDaQuestao.NUMERO_DE_ALTERNATIVAS) {
            return null;
        }
        List<Integer> contagem = new ArrayList<>();
        for (String valor : valores) {
            Integer numero = valor == null || valor.isBlank() ? Integer.valueOf(0) : inteiro(valor);
            if (numero == null || numero < 0) {
                return null;
            }
            contagem.add(numero);
        }
        return contagem;
    }

    private static Integer inteiro(String valor) {
        if (valor == null) {
            return null;
        }
        try {
            return Integer.valueOf(valor.strip());
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
