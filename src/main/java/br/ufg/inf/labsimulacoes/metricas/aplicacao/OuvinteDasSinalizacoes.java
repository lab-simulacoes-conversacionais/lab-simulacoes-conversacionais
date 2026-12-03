package br.ufg.inf.labsimulacoes.metricas.aplicacao;

import br.ufg.inf.labsimulacoes.eventos.SinalizacaoRegistrada;
import br.ufg.inf.labsimulacoes.eventos.SinalizacaoTriada;
import br.ufg.inf.labsimulacoes.metricas.dominio.RegistroDaSinalizacao;
import br.ufg.inf.labsimulacoes.metricas.dominio.SinalizacaoMedida.Gravidade;
import br.ufg.inf.labsimulacoes.metricas.dominio.SinalizacaoMedida.Situacao;
import br.ufg.inf.labsimulacoes.metricas.dominio.SinalizacoesMedidas;
import br.ufg.inf.labsimulacoes.metricas.dominio.TriagemDaSinalizacao;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

/**
 * Recebe as sinalizações e as triagens da Auditoria para a taxa de erros (RF-23, RF-24, RN-29). Métricas não
 * depende da Auditoria: tudo chega pelos eventos, só com ids e códigos.
 *
 * <p>São dois ouvintes, um por evento, e eles chegam em qualquer ordem: a triagem pode chegar antes do registro, e
 * as duas ordens terminam na mesma linha ({@link SinalizacoesMedidas}). Quem sinalizou, o perfil dele e quem triou
 * não são guardados nem registrados em log, porque os indicadores não avaliam pessoas (RN-31).
 *
 * <p>Cada ouvinte roda depois da transação de quem publicou, em outra transação. Se a gravação falhar, o evento
 * continua pendente no registro de publicação e é reprocessado quando a aplicação reiniciar.
 */
@Component
class OuvinteDasSinalizacoes {

    private final SinalizacoesMedidas sinalizacoes;

    OuvinteDasSinalizacoes(SinalizacoesMedidas sinalizacoes) {
        this.sinalizacoes = sinalizacoes;
    }

    @ApplicationModuleListener
    void sinalizacaoRegistrada(SinalizacaoRegistrada evento) {
        sinalizacoes.registrar(new RegistroDaSinalizacao(
                evento.sinalizacaoId(), evento.sessaoId(), evento.versaoId(), evento.ocorridoEm()));
    }

    /** A gravidade final é a que vale (RN-22); a percebida não entra nas métricas. */
    @ApplicationModuleListener
    void sinalizacaoTriada(SinalizacaoTriada evento) {
        sinalizacoes.triar(new TriagemDaSinalizacao(
                evento.sinalizacaoId(),
                evento.versaoId(),
                evento.confirmada() ? Situacao.CONFIRMADA : Situacao.DESCARTADA,
                evento.gravidadeFinal() == null ? null : Gravidade.valueOf(evento.gravidadeFinal()),
                evento.ocorridoEm()));
    }
}
