package br.ufg.inf.labsimulacoes.acesso.aplicacao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import br.ufg.inf.labsimulacoes.acesso.dominio.Perfil;
import br.ufg.inf.labsimulacoes.acesso.dominio.Turma;
import br.ufg.inf.labsimulacoes.acesso.dominio.Turmas;
import br.ufg.inf.labsimulacoes.acesso.dominio.Usuario;
import br.ufg.inf.labsimulacoes.acesso.dominio.Usuarios;
import br.ufg.inf.labsimulacoes.acesso.infraestrutura.PublicacaoDeEventos;
import java.util.List;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/** Usuários e turmas de exemplo para rodar o repositório na própria máquina. */
class DadosDeExemploTest {

    private static final String SENHA = "senha-de-exemplo";

    private final Usuarios usuarios = mock(Usuarios.class);
    private final Turmas turmas = mock(Turmas.class);
    private final CadastroDeUsuarios cadastro = mock(CadastroDeUsuarios.class);
    private final PublicacaoDeEventos eventos = mock(PublicacaoDeEventos.class);
    private final AtomicLong ids = new AtomicLong();

    private final DadosDeExemplo dados = new DadosDeExemplo(usuarios, turmas, cadastro, eventos, SENHA);

    @BeforeEach
    void bancoVazio() {
        when(usuarios.buscarPorEmail(anyString())).thenReturn(Optional.empty());
        when(turmas.listar()).thenReturn(List.of());
        when(cadastro.cadastrar(anyString(), anyString(), anyString(), any())).thenAnswer(chamada -> new Usuario(
                ids.incrementAndGet(), chamada.getArgument(0), chamada.getArgument(1), "hash", true,
                chamada.getArgument(3)));
    }

    @Test
    void bancoVazioRecebeUmUsuarioDeCadaPerfilEUmQueAcumulaDois() {
        dados.run(null);

        DadosDeExemplo.USUARIOS.forEach(exemplo ->
                verify(cadastro).cadastrar(exemplo.nome(), exemplo.email(), SENHA, exemplo.perfis()));
        assertThat(DadosDeExemplo.USUARIOS).extracting(DadosDeExemplo.UsuarioDeExemplo::perfis)
                .contains(Set.of(Perfil.ADMINISTRADOR), Set.of(Perfil.PROFESSOR), Set.of(Perfil.CURADOR),
                        Set.of(Perfil.PROFESSOR, Perfil.CURADOR));
    }

    /** RN-35: como no cadastro pelo administrador, a criação do perfil vai para o log. */
    @Test
    void cadaUsuarioCriadoVaiParaOLog() {
        dados.run(null);

        verify(eventos, times(DadosDeExemplo.USUARIOS.size()))
                .perfilAlterado(any(Long.class), any(Long.class), eq(Set.of()), any());
    }

    @Test
    void bancoVazioRecebeAsTurmas() {
        dados.run(null);

        DadosDeExemplo.TURMAS.forEach(turma -> verify(turmas).salvar(turma));
    }

    /** Subir de novo não duplica nada, e quem já existe não é alterado. */
    @Test
    void soCriaOQueFalta() {
        var existente = DadosDeExemplo.USUARIOS.get(0);
        when(usuarios.buscarPorEmail(existente.email())).thenReturn(Optional.of(
                new Usuario(99L, "Outro nome", existente.email(), "hash", true, Set.of(Perfil.ADMINISTRADOR))));
        Turma turmaExistente = DadosDeExemplo.TURMAS.get(0);
        when(turmas.listar()).thenReturn(List.of(new Turma(
                7L, turmaExistente.escola(), turmaExistente.anoSerie(), turmaExistente.turno(), turmaExistente.rotulo())));

        dados.run(null);

        verify(cadastro, never()).cadastrar(anyString(), eq(existente.email()), anyString(), any());
        verify(cadastro, times(DadosDeExemplo.USUARIOS.size() - 1)).cadastrar(anyString(), anyString(), anyString(), any());
        verify(turmas, never()).salvar(turmaExistente);
        verify(turmas, times(DadosDeExemplo.TURMAS.size() - 1)).salvar(any());
    }

    @Test
    void emailsDosExemplosSaoUnicos() {
        assertThat(DadosDeExemplo.USUARIOS).extracting(DadosDeExemplo.UsuarioDeExemplo::email).doesNotHaveDuplicates();
    }

    // --------------------------------------------------------------------------------------------
    // Quando existe
    // --------------------------------------------------------------------------------------------

    private final ApplicationContextRunner contexto = new ApplicationContextRunner()
            .withBean(Usuarios.class, () -> usuarios)
            .withBean(Turmas.class, () -> turmas)
            .withBean(CadastroDeUsuarios.class, () -> cadastro)
            .withBean(PublicacaoDeEventos.class, () -> eventos)
            .withUserConfiguration(DadosDeExemplo.class)
            .withPropertyValues("lab.dados-de-exemplo.senha=" + SENHA);

    @Test
    void existeNoPerfilLocalComAPropriedadeLigada() {
        contexto.withPropertyValues("spring.profiles.active=local", "lab.dados-de-exemplo.ativo=true")
                .run(aplicacao -> assertThat(aplicacao).hasSingleBean(DadosDeExemplo.class));
    }

    @Test
    void naoExisteNoPerfilProdMesmoComAPropriedadeLigada() {
        contexto.withPropertyValues("spring.profiles.active=prod", "lab.dados-de-exemplo.ativo=true")
                .run(aplicacao -> assertThat(aplicacao).doesNotHaveBean(DadosDeExemplo.class));
    }

    @Test
    void naoExisteComAPropriedadeDesligadaOuAusente() {
        contexto.withPropertyValues("spring.profiles.active=local", "lab.dados-de-exemplo.ativo=false")
                .run(aplicacao -> assertThat(aplicacao).doesNotHaveBean(DadosDeExemplo.class));
        contexto.withPropertyValues("spring.profiles.active=local")
                .run(aplicacao -> assertThat(aplicacao).doesNotHaveBean(DadosDeExemplo.class));
    }

    /**
     * Fora do Docker, vem desligado: uma VM que suba sem o perfil prod cai no local e não pode ganhar um
     * administrador com a senha do repositório.
     */
    @Test
    void foraDoDockerVemDesligado() throws Exception {
        var propriedades = new Properties();
        try (var arquivo = getClass().getResourceAsStream("/application-local.properties")) {
            propriedades.load(arquivo);
        }

        assertThat(propriedades.getProperty("lab.dados-de-exemplo.ativo")).isEqualTo("${DADOS_EXEMPLO:false}");
    }

    /** Os testes de integração contam com o banco sem os dados de exemplo. */
    @Test
    void testesDesligamOsDadosDeExemplo() throws Exception {
        var propriedades = new Properties();
        try (var arquivo = getClass().getResourceAsStream("/config/application-local.properties")) {
            propriedades.load(arquivo);
        }

        assertThat(propriedades.getProperty("lab.dados-de-exemplo.ativo")).isEqualTo("false");
    }
}
