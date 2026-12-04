package br.ufg.inf.labsimulacoes.cenarios.aplicacao;

import br.ufg.inf.labsimulacoes.cenarios.CotaDePerguntas;
import br.ufg.inf.labsimulacoes.cenarios.dominio.LimiteDePerguntasPorHora;
import br.ufg.inf.labsimulacoes.cenarios.dominio.PerguntasAoPersonagem;
import org.springframework.stereotype.Service;

/** RN-38: conta a pergunta na janela do usuário e aplica o limite. */
@Service
class CotaDePerguntasPorUsuario implements CotaDePerguntas {

    private final PerguntasAoPersonagem perguntas;
    private final LimiteDePerguntasPorHora limite;

    CotaDePerguntasPorUsuario(PerguntasAoPersonagem perguntas, LimiteDePerguntasPorHora limite) {
        this.perguntas = perguntas;
        this.limite = limite;
    }

    @Override
    public void consumir(long usuarioId) {
        limite.exigirDentro(perguntas.registrar(usuarioId, limite.janela()));
    }
}
