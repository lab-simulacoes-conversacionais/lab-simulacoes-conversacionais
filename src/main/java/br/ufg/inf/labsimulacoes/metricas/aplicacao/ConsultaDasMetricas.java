package br.ufg.inf.labsimulacoes.metricas.aplicacao;

import br.ufg.inf.labsimulacoes.acesso.TurmaDaEscola;
import br.ufg.inf.labsimulacoes.acesso.TurmasDaEscola;
import br.ufg.inf.labsimulacoes.metricas.dominio.CalculoDosIndicadores;
import br.ufg.inf.labsimulacoes.metricas.dominio.ComparacaoComAulaExpositiva;
import br.ufg.inf.labsimulacoes.metricas.dominio.ComparacaoMedida;
import br.ufg.inf.labsimulacoes.metricas.dominio.FiltroDasMetricas;
import br.ufg.inf.labsimulacoes.metricas.dominio.GrupoMedido;
import br.ufg.inf.labsimulacoes.metricas.dominio.Indicadores;
import br.ufg.inf.labsimulacoes.metricas.dominio.LeituraDasMetricas;
import br.ufg.inf.labsimulacoes.metricas.dominio.Medicao;
import br.ufg.inf.labsimulacoes.metricas.dominio.Recorte;
import br.ufg.inf.labsimulacoes.metricas.dominio.RecorteGrandeDemais;
import br.ufg.inf.labsimulacoes.metricas.dominio.SessaoMedida;
import br.ufg.inf.labsimulacoes.metricas.dominio.VisaoDasMetricas;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/**
 * A consulta dos indicadores do painel de métricas (RF-31): engajamento, uso, desempenho no quiz, taxa de erros
 * (RN-29) e a comparação com a aula expositiva (RN-30), sobre as tabelas de Métricas, que sobrevivem à exclusão das
 * conversas (RN-33). Cada consulta traz uma linha por sessão e o domínio calcula; o SQL não refaz a conta.
 *
 * <p>Quem vê o quê (decisão provisória, a confirmar pelo grupo; requisitos, seção 5.4):
 *
 * <ul>
 *   <li>o curador vê tudo, inclusive o recorte e o filtro por sessão, com a visão completa: todo resultado vem
 *       {@link Medicao.Disponivel};
 *   <li>o professor vê o total do filtro, os recortes por versão e por cenário e a comparação, com a visão restrita
 *       ({@link VisaoDasMetricas}): cada parte de cada conjunto, e cada lado da comparação, precisa de
 *       {@code metricas.indicadores.minimo-de-sessoes} sessões nas métricas, senão vem {@link Medicao.Insuficiente},
 *       sem nenhum número. Não filtra nem recorta por turma nem por sessão: só vê agregados da escola. É um desvio do
 *       RF-31, que pede os indicadores por turma, decidido pelo grupo e provisório, para o professor não ver os números
 *       das turmas de colegas; a RN-31 (indicadores agregados por turma) continua valendo para o curador, que vê por
 *       turma. Restringir às turmas dele não é possível: Métricas não sabe quem é o professor da sessão;
 *   <li>o administrador não vê. Quem tem os dois perfis vê como curador.
 * </ul>
 *
 * <p>Nada é agrupado, filtrado nem ordenado por professor (RN-31): os resultados vêm em ordem de id, nunca pelo valor
 * de um indicador. A visão depende só do papel de quem consulta, e não de quem é a pessoa.
 *
 * <p>Riscos aceitos na POC: o mínimo não impede que a diferença entre duas consultas revele os números de poucas
 * sessões; o grupo insuficiente ainda mostra o id da versão ou do cenário e, na comparação, a série; e as sinalizações
 * à parte ({@link br.ufg.inf.labsimulacoes.metricas.dominio.ForaDasMetricas#sinalizacoesSemSessao()} e
 * {@link br.ufg.inf.labsimulacoes.metricas.dominio.ForaDasMetricas#confirmadasDeSessoesAindaNaoMedidas()}) não passam
 * pelo mínimo, porque tratam dos erros da IA, e não da turma.
 *
 * <p>Os dias do período são os do fuso da escola ({@code metricas.indicadores.fuso}), pelo encerramento da sessão.
 *
 * <p>Cada consulta lê as sessões e as sinalizações em dois comandos. Com {@code REPEATABLE_READ}, o PostgreSQL usa o
 * mesmo retrato do banco nos dois, e o numerador e o denominador da taxa de erros (RN-29) vêm do mesmo momento; com
 * o padrão, {@code READ COMMITTED}, cada comando veria o que foi confirmado até ele. Só leitura: a transação não
 * grava, então não há conflito de serialização a tratar. Chamada dentro de uma transação que já existe, como num teste
 * {@code @Transactional}, a consulta entra nela, e o {@code REPEATABLE_READ} não vale: vale o isolamento de quem
 * abriu a transação.
 */
@Service
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class ConsultaDasMetricas {

    /** O recorte por sessão devolve no máximo esta quantidade de linhas; acima dela, pede um filtro mais estreito. */
    public static final int LIMITE_DO_RECORTE_POR_SESSAO = 500;

    private static final String PAPEL_COM_VISAO_COMPLETA = "ROLE_CURADOR";

    private final LeituraDasMetricas leitura;
    private final TurmasDaEscola turmas;
    private final ZoneId fuso;
    private final VisaoDasMetricas visaoRestrita;

    /** @throws IllegalArgumentException se o mínimo de sessões for menor que 1 */
    ConsultaDasMetricas(
            LeituraDasMetricas leitura,
            TurmasDaEscola turmas,
            @Value("${metricas.indicadores.fuso}") ZoneId fuso,
            @Value("${metricas.indicadores.minimo-de-sessoes}") int minimoDeSessoes) {
        this.leitura = leitura;
        this.turmas = turmas;
        this.fuso = fuso;
        this.visaoRestrita = VisaoDasMetricas.restrita(minimoDeSessoes);
    }

    /** Os indicadores de todas as sessões do filtro; sem filtro, o total. O professor não filtra por sessão nem turma. */
    @PreAuthorize("hasRole('CURADOR') or (hasRole('PROFESSOR') and #filtro?.sessaoId() == null"
            + " and #filtro?.turmaId() == null)")
    public Medicao<Indicadores> total(FiltroDasMetricas filtro) {
        Objects.requireNonNull(filtro, "filtro");
        Indicadores indicadores =
                CalculoDosIndicadores.calcular(leitura.sessoes(filtro, fuso), leitura.sinalizacoes(filtro, fuso));
        return visao().doConjunto(indicadores);
    }

    /**
     * Os indicadores de cada grupo do recorte, em ordem de id. Os recortes e os filtros por sessão e por turma são só do
     * curador.
     * O recorte por sessão tem no máximo {@value #LIMITE_DO_RECORTE_POR_SESSAO} linhas; para saber se passou, lê uma
     * sessão a mais que o limite, e nunca todas.
     *
     * @throws RecorteGrandeDemais se o recorte por sessão passar do limite
     */
    @PreAuthorize("hasRole('CURADOR') or (hasRole('PROFESSOR') and #filtro?.sessaoId() == null"
            + " and #filtro?.turmaId() == null"
            + " and #recorte != T(br.ufg.inf.labsimulacoes.metricas.dominio.Recorte).SESSAO"
            + " and #recorte != T(br.ufg.inf.labsimulacoes.metricas.dominio.Recorte).TURMA)")
    public List<GrupoMedido> porRecorte(Recorte recorte, FiltroDasMetricas filtro) {
        Objects.requireNonNull(recorte, "recorte");
        Objects.requireNonNull(filtro, "filtro");
        List<SessaoMedida> sessoes = recorte == Recorte.SESSAO
                ? leitura.sessoes(filtro, fuso, LIMITE_DO_RECORTE_POR_SESSAO + 1)
                : leitura.sessoes(filtro, fuso);
        if (recorte == Recorte.SESSAO && sessoes.size() > LIMITE_DO_RECORTE_POR_SESSAO) {
            throw new RecorteGrandeDemais(LIMITE_DO_RECORTE_POR_SESSAO);
        }
        VisaoDasMetricas visao = visao();
        return CalculoDosIndicadores.porRecorte(recorte, sessoes, leitura.sinalizacoes(filtro, fuso)).stream()
                .map(grupo -> new GrupoMedido(grupo.recorte(), grupo.id(), visao.doConjunto(grupo.indicadores())))
                .toList();
    }

    /**
     * RN-30: os grupos de mesma versão e mesma série com ao menos uma sessão de cada tipo, entre as sessões do filtro,
     * em ordem de versão e de série. Sem nenhum grupo assim, a lista vem vazia. Na visão restrita, o grupo com um lado
     * abaixo do mínimo aparece, com a comparação insuficiente. O professor não filtra por sessão nem turma.
     */
    @PreAuthorize("hasRole('CURADOR') or (hasRole('PROFESSOR') and #filtro?.sessaoId() == null"
            + " and #filtro?.turmaId() == null)")
    public List<ComparacaoMedida> comparacoes(FiltroDasMetricas filtro) {
        Objects.requireNonNull(filtro, "filtro");
        Map<Long, String> serieDaTurma =
                turmas.listar().stream().collect(Collectors.toMap(TurmaDaEscola::id, TurmaDaEscola::anoSerie));
        VisaoDasMetricas visao = visao();
        return ComparacaoComAulaExpositiva.disponiveis(leitura.sessoes(filtro, fuso), serieDaTurma).stream()
                .map(comparacao -> new ComparacaoMedida(
                        comparacao.versaoId(), comparacao.anoSerie(), visao.daComparacao(comparacao)))
                .toList();
    }

    /** A completa para o curador, mesmo que também seja professor; a restrita para os demais. */
    private VisaoDasMetricas visao() {
        Authentication autenticacao = SecurityContextHolder.getContext().getAuthentication();
        boolean completa = autenticacao != null && autenticacao.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .anyMatch(PAPEL_COM_VISAO_COMPLETA::equals);
        return completa ? VisaoDasMetricas.completa() : visaoRestrita;
    }
}
