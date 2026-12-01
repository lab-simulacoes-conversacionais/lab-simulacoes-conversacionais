package br.ufg.inf.labsimulacoes.cenarios.aplicacao;

import br.ufg.inf.labsimulacoes.acesso.UsuarioLogado;
import br.ufg.inf.labsimulacoes.cenarios.dominio.Cenario;
import br.ufg.inf.labsimulacoes.cenarios.dominio.CenarioNaoEncontrado;
import br.ufg.inf.labsimulacoes.cenarios.dominio.Cenarios;
import br.ufg.inf.labsimulacoes.cenarios.dominio.ConteudoDoCenario;
import br.ufg.inf.labsimulacoes.cenarios.dominio.Habilidades;
import br.ufg.inf.labsimulacoes.cenarios.dominio.Pagina;
import br.ufg.inf.labsimulacoes.cenarios.dominio.TrechoDoAcervo;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PostAuthorize;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Criação manual de cenários pelo professor ou curador (RF-06). O administrador não entra aqui, porque
 * não edita conteúdo pedagógico (RN-37).
 */
@Service
@PreAuthorize("hasAnyRole('PROFESSOR', 'CURADOR')")
public class AutoriaDeCenarios {

    private final Cenarios cenarios;
    private final Habilidades habilidades;
    private final UsuarioLogado usuarioLogado;

    AutoriaDeCenarios(Cenarios cenarios, Habilidades habilidades, UsuarioLogado usuarioLogado) {
        this.cenarios = cenarios;
        this.habilidades = habilidades;
        this.usuarioLogado = usuarioLogado;
    }

    /** O rascunho pode estar incompleto: as regras de conteúdo mínimo valem no envio à curadoria. */
    @Transactional
    public Cenario criar(ConteudoDoCenario conteudo) {
        exigirHabilidadesDoCatalogo(conteudo);
        return cenarios.salvar(Cenario.novo(usuarioLogado.id(), conteudo));
    }

    /** O professor vê só os próprios cenários, e o curador vê todos (RN-37). */
    @Transactional(readOnly = true)
    @PostAuthorize("hasRole('CURADOR') or returnObject.temAutor(@usuarioLogado.id())")
    public Cenario buscar(long id) {
        return cenarios.buscar(id).orElseThrow(() -> new CenarioNaoEncontrado(id));
    }

    /**
     * Os cenários de quem está logado, em qualquer status, os mais novos primeiro (RN-37). É por aqui
     * que o autor volta ao rascunho e lê a devolução do curador (RN-07).
     *
     * @param pagina a partir de 0
     * @param tamanho de 1 a {@link Pagina#TAMANHO_MAXIMO}
     * @throws IllegalArgumentException se a página for negativa ou o tamanho estiver fora da faixa
     */
    @Transactional(readOnly = true)
    public TrechoDoAcervo meusCenarios(int pagina, int tamanho) {
        return cenarios.listarDoAutor(usuarioLogado.id(), new Pagina(pagina, tamanho));
    }

    /** Só o autor edita o próprio rascunho (Figura 3 dos requisitos). */
    @Transactional
    public Cenario alterarRascunho(long id, ConteudoDoCenario conteudo) {
        Cenario cenario = doAutorParaAlterar(id);
        exigirHabilidadesDoCatalogo(conteudo);
        return cenarios.salvar(cenario.alterarRascunho(conteudo));
    }

    /**
     * Como {@link #alterarRascunho}, mantendo o quiz gravado: para o editor que não traz o quiz, como a aba
     * aberta antes de a IA sugerir o quiz (RF-27, RN-04).
     */
    @Transactional
    public Cenario alterarRascunhoMantendoQuiz(long id, ConteudoDoCenario conteudo) {
        Cenario cenario = doAutorParaAlterar(id);
        exigirHabilidadesDoCatalogo(conteudo);
        return cenarios.salvar(cenario.alterarRascunhoMantendoQuiz(conteudo));
    }

    private Cenario doAutorParaAlterar(long id) {
        Cenario cenario = cenarios.buscarParaAlterar(id).orElseThrow(() -> new CenarioNaoEncontrado(id));
        if (!cenario.temAutor(usuarioLogado.id())) {
            throw new AccessDeniedException("Só o autor edita o rascunho do cenário");
        }
        return cenario;
    }

    private void exigirHabilidadesDoCatalogo(ConteudoDoCenario conteudo) {
        habilidades.exigirNoCatalogo(conteudo.habilidadesCitadas());
    }
}
