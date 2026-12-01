package br.ufg.inf.labsimulacoes.cenarios;

import static org.assertj.core.api.Assertions.assertThat;

import br.ufg.inf.labsimulacoes.InfraestruturaDeTeste;
import br.ufg.inf.labsimulacoes.acesso.aplicacao.CadastroDeUsuarios;
import br.ufg.inf.labsimulacoes.acesso.dominio.Perfil;
import br.ufg.inf.labsimulacoes.acesso.dominio.Usuario;
import br.ufg.inf.labsimulacoes.cenarios.dominio.Cenario;
import br.ufg.inf.labsimulacoes.cenarios.dominio.Cenarios;
import br.ufg.inf.labsimulacoes.cenarios.dominio.ConteudosDeTeste;
import br.ufg.inf.labsimulacoes.cenarios.dominio.ExigenciaDoQuiz;
import br.ufg.inf.labsimulacoes.cenarios.dominio.HabilidadeBncc;
import br.ufg.inf.labsimulacoes.cenarios.dominio.Habilidades;
import br.ufg.inf.labsimulacoes.cenarios.dominio.QuizDoCenario;
import java.io.IOException;
import java.net.URI;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;

/**
 * RN-26 com a exigência do quiz ligada ({@code cenarios.quiz.obrigatorio}), como vai ficar quando o autor
 * tiver a tela para cadastrar o quiz.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "cenarios.quiz.obrigatorio=true")
@Import(InfraestruturaDeTeste.class)
class QuizObrigatorioPelaTelaTest {

    private static final String SENHA = "uma senha de teste";
    private static final AtomicInteger SEQUENCIA = new AtomicInteger();

    /** Código que nenhum outro teste usa, para o cache do catálogo não trazer resultado de outro teste. */
    private static final String HABILIDADE = "EF09HI96";

    @LocalServerPort
    private int porta;

    @Autowired
    private CadastroDeUsuarios cadastro;

    @Autowired
    private Habilidades habilidades;

    @Autowired
    private Cenarios cenarios;

    @BeforeEach
    void prepararCatalogo() {
        habilidades.gravar(List.of(
                new HabilidadeBncc(HABILIDADE, "Relacionar a Revolução Industrial ao trabalho.", "EF", List.of(9),
                        "História"),
                // A do conteúdo completo de ConteudosDeTeste.
                new HabilidadeBncc("EF08HI03", "Descrição", "EF", List.of(8), "História")));
    }

    @Test
    void envioSemQuizSalvaORascunhoEDizQueFaltaOQuiz() throws Exception {
        var navegador = logado(novoUsuario(Perfil.PROFESSOR).email());

        var resposta = navegador.postForm("/cenarios", completoSemQuiz("Sem quiz obrigatório") + "&acao=enviar");

        String editor = Navegador.local(resposta);
        assertThat(editor).matches(".*/cenarios/\\d+/editar");
        assertThat(navegador.get(URI.create(editor).getPath()).body())
                .contains("ainda não pode ir à curadoria")
                .contains("quiz com 3 a 10 questões");
    }

    @Test
    void envioComOQuizVaiACuradoria() throws Exception {
        var navegador = logado(novoUsuario(Perfil.PROFESSOR).email());

        var resposta = navegador.postForm("/cenarios",
                completoSemQuiz("Com quiz obrigatório") + QuizNoFormulario.minimo(HABILIDADE) + "&acao=enviar");

        assertThat(Navegador.local(resposta)).endsWith("/cenarios/enviado");
    }

    @Test
    void pendenciasMostramOQuizNaEtapaDoQuiz() throws Exception {
        var navegador = logado(novoUsuario(Perfil.PROFESSOR).email());

        assertThat(navegador.postForm("/cenarios/pendencias", completoSemQuiz("Quiz curto")).body())
                .contains("Quiz com 3 a 10 questões")
                .contains("data-ir-para=\"4\"");
    }

    /** A versão que foi à curadoria sem o quiz, antes da exigência, volta ao autor em vez de ser aprovada. */
    @Test
    void versaoEmCuradoriaSemQuizNaoEAprovadaEACuradoriaDizPorque() throws Exception {
        Usuario autora = novoUsuario(Perfil.PROFESSOR);
        var semQuiz = ConteudosDeTeste.completo().comQuiz(QuizDoCenario.vazio());
        long id = cenarios.salvar(cenarios.salvar(Cenario.novo(autora.id(), semQuiz))
                .enviarACuradoria(autora.id(), ExigenciaDoQuiz.DESLIGADA)).id();
        var curador = logado(novoUsuario(Perfil.CURADOR).email());

        var resposta = curador.postForm("/curadoria/" + id + "/aprovar", "");

        assertThat(Navegador.local(resposta)).endsWith("/curadoria?cenario=" + id);
        assertThat(curador.get("/curadoria?cenario=" + id).body())
                .contains("Esta versão não pode ser aprovada, porque falta: quiz com 3 a 10 questões")
                .contains("Devolva ao autor com um comentário.");
    }

    private Usuario novoUsuario(Perfil perfil) {
        String email = perfil.name().toLowerCase() + ".quiz" + SEQUENCIA.incrementAndGet() + "@escola.test";
        return cadastro.cadastrar("Pessoa de Teste", email, SENHA, Set.of(perfil));
    }

    private Navegador logado(String email) throws IOException, InterruptedException {
        return Navegador.logado(porta, email, SENHA);
    }

    private static String completoSemQuiz(String titulo) {
        return "titulo=" + Navegador.cod(titulo)
                + "&personagem=" + Navegador.cod("Operária de 1850")
                + "&papelDaIa=" + Navegador.cod("Conta a rotina da fábrica em primeira pessoa")
                + "&contexto=" + Navegador.cod("Manchester, 1850")
                + "&objetivos=" + Navegador.cod("Relacionar indústria e trabalho")
                + "&componente=" + Navegador.cod("História")
                + "&ano=9"
                + "&habilidades=" + HABILIDADE
                + "&limitesDeAssunto=" + Navegador.cod("Não inventar fatos")
                + "&fontes=" + Navegador.cod("Livro didático da rede")
                + "&faixaEtaria=" + Navegador.cod("14 a 15 anos")
                + "&duracaoPrevistaMin=20";
    }
}
