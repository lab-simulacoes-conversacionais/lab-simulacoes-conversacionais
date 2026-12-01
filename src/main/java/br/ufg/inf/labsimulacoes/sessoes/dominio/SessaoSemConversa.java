package br.ufg.inf.labsimulacoes.sessoes.dominio;

/**
 * RF-30: a sessão de controle é uma aula expositiva, sem simulação. Ela não recebe pergunta da turma nem
 * resposta do personagem.
 */
public class SessaoSemConversa extends RuntimeException {

    public SessaoSemConversa(Long sessaoId) {
        super("A sessão " + sessaoId + " é de controle e não tem conversa com o personagem (RF-30)");
    }
}
