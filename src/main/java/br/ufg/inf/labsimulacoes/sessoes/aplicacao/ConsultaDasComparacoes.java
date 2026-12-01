package br.ufg.inf.labsimulacoes.sessoes.aplicacao;

import br.ufg.inf.labsimulacoes.acesso.TurmaDaEscola;
import br.ufg.inf.labsimulacoes.acesso.TurmasDaEscola;
import br.ufg.inf.labsimulacoes.sessoes.ComparacaoDisponivel;
import br.ufg.inf.labsimulacoes.sessoes.ComparacoesComControle;
import br.ufg.inf.labsimulacoes.sessoes.dominio.ComparacaoComControle;
import br.ufg.inf.labsimulacoes.sessoes.dominio.Sessoes;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * RN-30: lê as sessões encerradas e a série das turmas, pela API de Acesso, e deixa a regra da comparação com a
 * {@link ComparacaoComControle}.
 */
@Service
@PreAuthorize("isAuthenticated()")
@Transactional(readOnly = true)
class ConsultaDasComparacoes implements ComparacoesComControle {

    private final Sessoes sessoes;
    private final TurmasDaEscola turmas;

    ConsultaDasComparacoes(Sessoes sessoes, TurmasDaEscola turmas) {
        this.sessoes = sessoes;
        this.turmas = turmas;
    }

    @Override
    public List<ComparacaoDisponivel> disponiveis() {
        Map<Long, String> serieDaTurma =
                turmas.listar().stream().collect(Collectors.toMap(TurmaDaEscola::id, TurmaDaEscola::anoSerie));
        return ComparacaoComControle.disponiveis(sessoes.encerradasParaComparacao(), serieDaTurma).stream()
                .map(comparacao -> new ComparacaoDisponivel(
                        comparacao.versaoId(), comparacao.anoSerie(), comparacao.simulacoes(), comparacao.controles()))
                .toList();
    }
}
