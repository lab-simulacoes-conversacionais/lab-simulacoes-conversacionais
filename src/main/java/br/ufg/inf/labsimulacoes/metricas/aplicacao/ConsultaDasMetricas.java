package br.ufg.inf.labsimulacoes.metricas.aplicacao;

import br.ufg.inf.labsimulacoes.acesso.TurmaDaEscola;
import br.ufg.inf.labsimulacoes.acesso.TurmasDaEscola;
import br.ufg.inf.labsimulacoes.metricas.dominio.CalculoDosIndicadores;
import br.ufg.inf.labsimulacoes.metricas.dominio.ComparacaoComAulaExpositiva;
import br.ufg.inf.labsimulacoes.metricas.dominio.FiltroDasMetricas;
import br.ufg.inf.labsimulacoes.metricas.dominio.Indicadores;
import br.ufg.inf.labsimulacoes.metricas.dominio.IndicadoresDoGrupo;
import br.ufg.inf.labsimulacoes.metricas.dominio.LeituraDasMetricas;
import br.ufg.inf.labsimulacoes.metricas.dominio.Recorte;
import br.ufg.inf.labsimulacoes.metricas.dominio.RecorteGrandeDemais;
import br.ufg.inf.labsimulacoes.metricas.dominio.SessaoMedida;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/**
 * A consulta dos indicadores do painel de métricas (RF-31): engajamento, uso, desempenho no quiz, taxa de erros
 * (RN-29) e a comparação com a aula expositiva (RN-30), sobre as tabelas de Métricas, que sobrevivem à exclusão das
 * conversas (RN-33). Cada consulta traz uma linha por sessão e o domínio calcula; o SQL não refaz a conta.
 *
 * <p>Quem vê o quê (decisão provisória, requisitos, seção do RF-31): o curador vê tudo, inclusive o recorte por
 * sessão e o filtro por sessão; o professor vê os recortes agregados (versão, cenário, turma e o total do período) e
 * a comparação; o administrador não vê. Nada é agrupado, filtrado nem ordenado por professor (RN-31): os resultados
 * vêm em ordem de id, nunca pelo valor de um indicador.
 *
 * <p>Os dias do período são os do fuso da escola ({@code metricas.indicadores.fuso}), pelo encerramento da sessão.
 *
 * <p>Cada consulta lê as sessões e as sinalizações em dois comandos. Com {@code REPEATABLE_READ}, o PostgreSQL usa o
 * mesmo retrato do banco nos dois, e o numerador e o denominador da taxa de erros (RN-29) vêm do mesmo momento; com
 * o padrão, {@code READ COMMITTED}, cada comando veria o que foi confirmado até ele. Só leitura: a transação não
 * grava, então não há conflito de serialização a tratar.
 */
@Service
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class ConsultaDasMetricas {

    /** O recorte por sessão devolve no máximo esta quantidade de linhas; acima dela, pede um filtro mais estreito. */
    public static final int LIMITE_DO_RECORTE_POR_SESSAO = 500;

    private final LeituraDasMetricas leitura;
    private final TurmasDaEscola turmas;
    private final ZoneId fuso;

    ConsultaDasMetricas(
            LeituraDasMetricas leitura, TurmasDaEscola turmas, @Value("${metricas.indicadores.fuso}") ZoneId fuso) {
        this.leitura = leitura;
        this.turmas = turmas;
        this.fuso = fuso;
    }

    /** Os indicadores de todas as sessões do filtro; sem filtro, o total. O professor não filtra por sessão. */
    @PreAuthorize("hasRole('CURADOR') or (hasRole('PROFESSOR') and #filtro?.sessaoId() == null)")
    public Indicadores total(FiltroDasMetricas filtro) {
        Objects.requireNonNull(filtro, "filtro");
        return CalculoDosIndicadores.calcular(leitura.sessoes(filtro, fuso), leitura.sinalizacoes(filtro, fuso));
    }

    /**
     * Os indicadores de cada grupo do recorte, em ordem de id. O recorte por sessão é só do curador e tem no máximo
     * {@value #LIMITE_DO_RECORTE_POR_SESSAO} linhas; para saber se passou, lê uma sessão a mais que o limite, e nunca
     * todas.
     *
     * @throws RecorteGrandeDemais se o recorte por sessão passar do limite
     */
    @PreAuthorize("hasRole('CURADOR') or (hasRole('PROFESSOR') and #filtro?.sessaoId() == null"
            + " and #recorte != T(br.ufg.inf.labsimulacoes.metricas.dominio.Recorte).SESSAO)")
    public List<IndicadoresDoGrupo> porRecorte(Recorte recorte, FiltroDasMetricas filtro) {
        Objects.requireNonNull(recorte, "recorte");
        Objects.requireNonNull(filtro, "filtro");
        List<SessaoMedida> sessoes = recorte == Recorte.SESSAO
                ? leitura.sessoes(filtro, fuso, LIMITE_DO_RECORTE_POR_SESSAO + 1)
                : leitura.sessoes(filtro, fuso);
        if (recorte == Recorte.SESSAO && sessoes.size() > LIMITE_DO_RECORTE_POR_SESSAO) {
            throw new RecorteGrandeDemais(LIMITE_DO_RECORTE_POR_SESSAO);
        }
        return CalculoDosIndicadores.porRecorte(recorte, sessoes, leitura.sinalizacoes(filtro, fuso));
    }

    /**
     * RN-30: os grupos de mesma versão e mesma série com ao menos uma sessão de cada tipo, entre as sessões do filtro,
     * em ordem de versão e de série. Sem nenhum grupo assim, a lista vem vazia.
     */
    @PreAuthorize("hasRole('CURADOR') or (hasRole('PROFESSOR') and #filtro?.sessaoId() == null)")
    public List<ComparacaoComAulaExpositiva> comparacoes(FiltroDasMetricas filtro) {
        Objects.requireNonNull(filtro, "filtro");
        Map<Long, String> serieDaTurma =
                turmas.listar().stream().collect(Collectors.toMap(TurmaDaEscola::id, TurmaDaEscola::anoSerie));
        return ComparacaoComAulaExpositiva.disponiveis(leitura.sessoes(filtro, fuso), serieDaTurma);
    }
}
