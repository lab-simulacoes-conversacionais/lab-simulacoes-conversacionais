package br.ufg.inf.labsimulacoes.sessoes.infraestrutura;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * A trava da retenção só vale numa transação (RN-33). Sem banco: fora de uma transação, a trava se soltaria logo
 * depois da consulta, então nem chega a ser pedida. No contexto do Spring, a exceção chega traduzida pelo
 * {@code @Repository}.
 */
class TravaDaRetencaoTest {

    @Test
    void travaExigeTransacao() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);

        assertThatThrownBy(() -> new ExclusaoDasConversasJdbc(jdbc).travarExecucao())
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("A retenção das conversas precisa rodar numa transação");
        verifyNoInteractions(jdbc);
    }
}
