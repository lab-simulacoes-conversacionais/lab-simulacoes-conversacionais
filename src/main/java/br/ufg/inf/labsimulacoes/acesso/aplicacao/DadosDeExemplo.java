package br.ufg.inf.labsimulacoes.acesso.aplicacao;

import br.ufg.inf.labsimulacoes.acesso.dominio.Perfil;
import br.ufg.inf.labsimulacoes.acesso.dominio.Turma;
import br.ufg.inf.labsimulacoes.acesso.dominio.Turmas;
import br.ufg.inf.labsimulacoes.acesso.dominio.Usuario;
import br.ufg.inf.labsimulacoes.acesso.dominio.Usuarios;
import br.ufg.inf.labsimulacoes.acesso.infraestrutura.PublicacaoDeEventos;
import java.util.List;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Usuários e turmas de exemplo para quem roda o repositório na própria máquina: cada perfil, e um usuário
 * que acumula dois, já existem ao subir, sem precisar cadastrar nada antes de testar (RF-02, RF-04).
 *
 * <p>Só existe no perfil {@code local} e com {@code lab.dados-de-exemplo.ativo}, que os testes desligam.
 * Nunca roda no {@code prod}. Cria só o que falta, pelo e-mail do usuário e pela identificação da turma,
 * então subir de novo não duplica nada e não mexe no que a pessoa alterou.
 *
 * <p>Roda antes do {@link AdministradorInicial}: com o administrador de exemplo criado, ele não avisa que
 * falta um.
 */
@Component
@Profile("local")
@ConditionalOnProperty(name = "lab.dados-de-exemplo.ativo", havingValue = "true")
@Order(Ordered.HIGHEST_PRECEDENCE)
class DadosDeExemplo implements ApplicationRunner {

    private static final Logger LOG = LoggerFactory.getLogger(DadosDeExemplo.class);

    static final List<UsuarioDeExemplo> USUARIOS = List.of(
            new UsuarioDeExemplo("Ana Administradora", "admin@lab.local", Set.of(Perfil.ADMINISTRADOR)),
            new UsuarioDeExemplo("Paula Professora", "professora@lab.local", Set.of(Perfil.PROFESSOR)),
            new UsuarioDeExemplo("Pedro Professor", "professor@lab.local", Set.of(Perfil.PROFESSOR)),
            new UsuarioDeExemplo("Clara Curadora", "curadora@lab.local", Set.of(Perfil.CURADOR)),
            // RN-36: tem os dois perfis, mas não aprova o cenário que criou.
            new UsuarioDeExemplo("Rui Professor e Curador", "professor.curador@lab.local",
                    Set.of(Perfil.PROFESSOR, Perfil.CURADOR)));

    static final List<Turma> TURMAS = List.of(
            Turma.nova("Escola de Exemplo", "6º ano", "Matutino", "A"),
            Turma.nova("Escola de Exemplo", "8º ano", "Matutino", "A"),
            Turma.nova("Escola de Exemplo", "8º ano", "Vespertino", "B"),
            Turma.nova("Escola de Exemplo", "9º ano", "Vespertino", "A"));

    private final Usuarios usuarios;
    private final Turmas turmas;
    private final CadastroDeUsuarios cadastro;
    private final PublicacaoDeEventos eventos;
    private final String senha;

    DadosDeExemplo(
            Usuarios usuarios,
            Turmas turmas,
            CadastroDeUsuarios cadastro,
            PublicacaoDeEventos eventos,
            @Value("${lab.dados-de-exemplo.senha}") String senha) {
        this.usuarios = usuarios;
        this.turmas = turmas;
        this.cadastro = cadastro;
        this.eventos = eventos;
        this.senha = senha;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments argumentos) {
        int usuariosCriados = criarUsuarios();
        int turmasCriadas = criarTurmas();
        if (usuariosCriados + turmasCriadas > 0) {
            LOG.info("Dados de exemplo criados: {} usuários e {} turmas. Veja o README, seção Dados de exemplo.",
                    usuariosCriados, turmasCriadas);
        }
    }

    private int criarUsuarios() {
        int criados = 0;
        for (UsuarioDeExemplo exemplo : USUARIOS) {
            if (usuarios.buscarPorEmail(exemplo.email()).isPresent()) {
                continue;
            }
            Usuario novo = cadastro.cadastrar(exemplo.nome(), exemplo.email(), senha, exemplo.perfis());
            // Como no administrador inicial: ninguém está logado, e o próprio usuário aparece como autor (RN-35).
            eventos.perfilAlterado(novo.id(), novo.id(), Set.of(), novo.perfis());
            criados++;
        }
        return criados;
    }

    private int criarTurmas() {
        List<Turma> existentes = turmas.listar();
        int criadas = 0;
        for (Turma exemplo : TURMAS) {
            if (existentes.stream().noneMatch(turma -> turma.mesmaIdentificacaoQue(exemplo))) {
                turmas.salvar(exemplo);
                criadas++;
            }
        }
        return criadas;
    }

    record UsuarioDeExemplo(String nome, String email, Set<Perfil> perfis) {}
}
