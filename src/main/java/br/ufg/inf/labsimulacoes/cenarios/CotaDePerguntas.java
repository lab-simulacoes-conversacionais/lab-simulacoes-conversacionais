package br.ufg.inf.labsimulacoes.cenarios;

/**
 * Cota de perguntas ao personagem por usuário (RN-38), somando o teste do curador, deste módulo, e as
 * perguntas da sessão em sala, do módulo Sessões. Fica aqui porque a Sessões já depende da Cenários, e
 * não o contrário.
 *
 * <p>Não confere perfil: quem chama é um caso de uso que já conferiu, e passa o id do usuário logado.
 */
public interface CotaDePerguntas {

    /**
     * Conta mais uma pergunta do usuário. Chame logo antes de gravar a pergunta que vai ao personagem,
     * depois dos tetos do próprio caminho: uma pergunta conta mesmo se a gravação ou o provedor falharem
     * depois.
     *
     * @throws CotaDePerguntasEsgotada se o usuário já fez todas as perguntas da janela
     */
    void consumir(long usuarioId);
}
