package br.ufg.inf.labsimulacoes.metricas.aplicacao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

import br.ufg.inf.labsimulacoes.acesso.TurmasDaEscola;
import br.ufg.inf.labsimulacoes.metricas.dominio.FiltroDasMetricas;
import br.ufg.inf.labsimulacoes.metricas.dominio.LeituraDasMetricas;
import br.ufg.inf.labsimulacoes.metricas.dominio.Recorte;
import br.ufg.inf.labsimulacoes.metricas.dominio.RecorteGrandeDemais;
import br.ufg.inf.labsimulacoes.metricas.dominio.SessaoMedida;
import br.ufg.inf.labsimulacoes.metricas.dominio.SinalizacaoMedida;
import br.ufg.inf.labsimulacoes.metricas.dominio.TipoDaSessao;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.LongStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * O recorte por sessão tem um limite de linhas, conferido sem carregar todas as sessões: a consulta pede ao banco uma
 * a mais que o limite. Os outros recortes e o total não têm limite. Sem banco nem Spring; a consulta roda como curador,
 * com a visão completa.
 */
class LimiteDoRecortePorSessaoTest {

    @BeforeEach
    void entrarComoCurador() {
        SecurityContextHolder.getContext()
                .setAuthentication(new TestingAuthenticationToken("alguem", null, "ROLE_CURADOR"));
    }

    @AfterEach
    void sair() {
        SecurityContextHolder.clearContext();
    }

    private static final ZoneId FUSO = ZoneId.of("America/Sao_Paulo");
    private static final int LIMITE = ConsultaDasMetricas.LIMITE_DO_RECORTE_POR_SESSAO;

    @Test
    void recortePorSessaoAcimaDoLimitePedeUmFiltroMaisEstreitoSemCarregarTudo() {
        var leitura = new LeituraFalsa(600);
        var consulta = consultaCom(leitura);

        assertThatThrownBy(() -> consulta.porRecorte(Recorte.SESSAO, FiltroDasMetricas.nenhum()))
                .isInstanceOfSatisfying(RecorteGrandeDemais.class, erro -> assertThat(erro.limite()).isEqualTo(500))
                .hasMessage("O recorte por sessão teria mais de 500 sessões. Escolha um período menor, uma turma, uma"
                        + " versão ou um cenário.");
        assertThat(leitura.maximosPedidos).containsExactly(LIMITE + 1);
        assertThat(leitura.maiorLeitura).isEqualTo(LIMITE + 1);
    }

    @Test
    void noLimiteORecortePorSessaoPassa() {
        var leitura = new LeituraFalsa(LIMITE);

        assertThat(consultaCom(leitura).porRecorte(Recorte.SESSAO, FiltroDasMetricas.nenhum())).hasSize(500);
        assertThat(leitura.maximosPedidos).containsExactly(LIMITE + 1);
    }

    /** Sem limite, os outros recortes leem todas as sessões do filtro. */
    @ParameterizedTest
    @EnumSource(value = Recorte.class, names = "SESSAO", mode = EnumSource.Mode.EXCLUDE)
    void outrosRecortesNaoTemLimite(Recorte recorte) {
        var leitura = new LeituraFalsa(LIMITE + 1);

        assertThat(consultaCom(leitura).porRecorte(recorte, FiltroDasMetricas.nenhum())).hasSize(1);
        assertThat(leitura.maximosPedidos).isEmpty();
        assertThat(leitura.maiorLeitura).isEqualTo(LIMITE + 1);
    }

    @Test
    void totalNaoTemLimite() {
        var leitura = new LeituraFalsa(LIMITE + 1);

        assertThat(consultaCom(leitura).total(FiltroDasMetricas.nenhum()).disponivel().simulacao().engajamento().sessoes())
                .isEqualTo(501);
        assertThat(leitura.maximosPedidos).isEmpty();
    }

    private static ConsultaDasMetricas consultaCom(LeituraDasMetricas leitura) {
        return new ConsultaDasMetricas(leitura, mock(TurmasDaEscola.class), FUSO, 3);
    }

    /** As sessões de uma mesma versão, cenário e turma; guarda os máximos pedidos e a maior lista devolvida. */
    private static final class LeituraFalsa implements LeituraDasMetricas {

        private final List<SessaoMedida> todas;
        private final List<Integer> maximosPedidos = new ArrayList<>();
        private int maiorLeitura;

        LeituraFalsa(int sessoes) {
            todas = LongStream.rangeClosed(1, sessoes)
                    .mapToObj(id -> new SessaoMedida(
                            id, 20, 200, 7, TipoDaSessao.SIMULACAO, 3, null, null, Instant.parse("2026-11-30T15:00:00Z")))
                    .toList();
        }

        @Override
        public List<SessaoMedida> sessoes(FiltroDasMetricas filtro, ZoneId fuso) {
            return lidas(todas);
        }

        @Override
        public List<SessaoMedida> sessoes(FiltroDasMetricas filtro, ZoneId fuso, int maximo) {
            maximosPedidos.add(maximo);
            return lidas(todas.subList(0, Math.min(maximo, todas.size())));
        }

        @Override
        public List<SinalizacaoMedida> sinalizacoes(FiltroDasMetricas filtro, ZoneId fuso) {
            return List.of();
        }

        private List<SessaoMedida> lidas(List<SessaoMedida> sessoes) {
            maiorLeitura = Math.max(maiorLeitura, sessoes.size());
            return sessoes;
        }
    }
}
