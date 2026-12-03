package br.ufg.inf.labsimulacoes.metricas.aplicacao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;

import br.ufg.inf.labsimulacoes.InfraestruturaDeTeste;
import br.ufg.inf.labsimulacoes.metricas.dominio.FiltroDasMetricas;
import br.ufg.inf.labsimulacoes.metricas.dominio.LeituraDasMetricas;
import br.ufg.inf.labsimulacoes.metricas.dominio.TaxaDeErros;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.ZoneId;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

/**
 * RF-31: cada consulta dos indicadores lê as sessões e as sinalizações no mesmo retrato do banco, para o numerador e
 * o denominador da taxa de erros (RN-29) virem do mesmo momento.
 *
 * <p>Entre a leitura das sessões e a das sinalizações, outra conexão grava e confirma uma sinalização confirmada da
 * mesma sessão. A consulta em andamento não pode vê-la; a seguinte, sim. O isolamento é lido de dentro da própria
 * transação da consulta, para provar que o gerenciador de transações do projeto (o do JPA) o aplicou à conexão que o
 * JdbcTemplate usa.
 *
 * <p>Sem {@code @Transactional} no teste: a consulta precisa abrir a própria transação, e a gravação do meio precisa
 * ser confirmada. Os dados usam ids negativos, só deste teste, e são apagados no fim.
 */
@SpringBootTest
@Import(InfraestruturaDeTeste.class)
class UmSnapshotPorConsultaTest {

    private static final long VERSAO = -9_401;
    private static final long CENARIO = -9_401;
    private static final long SESSAO = -9_401;
    private static final long JA_CONFIRMADA = -9_401;
    private static final long CONFIRMADA_NO_MEIO = -9_402;
    private static final FiltroDasMetricas DA_VERSAO = new FiltroDasMetricas(null, VERSAO, null, null, null);

    @Autowired
    private ConsultaDasMetricas consulta;

    @MockitoSpyBean
    private LeituraDasMetricas leitura;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private DataSource banco;

    @BeforeEach
    void gravarUmaSessaoComUmaSinalizacao() {
        apagar();
        jdbc.update("INSERT INTO metrica_versao VALUES (?, ?, now())", VERSAO, CENARIO);
        jdbc.update("""
                INSERT INTO metrica_sessao VALUES (?, ?, -1, 'SIMULACAO', 4, 12, 10, 1500, 300,
                    '2001-06-12T14:00:00Z', '2001-06-12T15:00:00Z', '2001-06-12T15:00:00Z')""", SESSAO, VERSAO);
        sinalizacao(jdbc, JA_CONFIRMADA);
        SecurityContextHolder.getContext()
                .setAuthentication(new TestingAuthenticationToken("alguem", null, "ROLE_CURADOR"));
    }

    @AfterEach
    void apagarESair() {
        SecurityContextHolder.clearContext();
        apagar();
    }

    @Test
    void segundaLeituraNaoVeOQueFoiConfirmadoDepoisDaPrimeira() {
        AtomicReference<String> isolamento = new AtomicReference<>();
        AtomicBoolean gravou = new AtomicBoolean();
        doAnswer(chamada -> {
            Object sessoes = chamada.callRealMethod();
            if (gravou.compareAndSet(false, true)) {
                isolamento.set(jdbc.queryForObject("SHOW transaction_isolation", String.class));
                confirmarEmOutraConexao();
            }
            return sessoes;
        }).when(leitura).sessoes(any(FiltroDasMetricas.class), any(ZoneId.class));

        TaxaDeErros durante = consulta.total(DA_VERSAO).disponivel().taxaDeErros();
        TaxaDeErros depois = consulta.total(DA_VERSAO).disponivel().taxaDeErros();

        assertThat(durante).as("a consulta não vê o que foi confirmado no meio dela").isEqualTo(new TaxaDeErros(1, 10, 0));
        assertThat(depois).as("a gravação do meio foi confirmada").isEqualTo(new TaxaDeErros(2, 10, 0));
        assertThat(isolamento.get()).isEqualTo("repeatable read");
    }

    /** Numa conexão do pool fora da transação da consulta, que confirma sozinha. */
    private void confirmarEmOutraConexao() throws SQLException {
        try (Connection outra = banco.getConnection();
                PreparedStatement comando = outra.prepareStatement("""
                        INSERT INTO metrica_sinalizacao
                        VALUES (?, ?, ?, 'CONFIRMADA', 'MODERADA', now(), now(), now())""")) {
            assertThat(outra.getAutoCommit()).isTrue();
            comando.setLong(1, CONFIRMADA_NO_MEIO);
            comando.setLong(2, SESSAO);
            comando.setLong(3, VERSAO);
            comando.executeUpdate();
        }
    }

    private static void sinalizacao(JdbcTemplate jdbc, long id) {
        jdbc.update("INSERT INTO metrica_sinalizacao VALUES (?, ?, ?, 'CONFIRMADA', 'MODERADA', now(), now(), now())",
                id, SESSAO, VERSAO);
    }

    private void apagar() {
        jdbc.update("DELETE FROM metrica_sinalizacao WHERE sinalizacao_id IN (?, ?)", JA_CONFIRMADA, CONFIRMADA_NO_MEIO);
        jdbc.update("DELETE FROM metrica_sessao WHERE sessao_id = ?", SESSAO);
        jdbc.update("DELETE FROM metrica_versao WHERE versao_id = ?", VERSAO);
    }
}
