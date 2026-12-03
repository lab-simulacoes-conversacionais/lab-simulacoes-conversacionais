package br.ufg.inf.labsimulacoes.metricas.dominio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.RecordComponent;
import java.util.Arrays;
import org.junit.jupiter.api.Test;

/** O resultado da consulta: os números, ou o aviso de sessões de menos, que não traz nenhum número das aulas. */
class MedicaoTest {

    /** O único componente do insuficiente é o mínimo configurado: nem os indicadores, nem o que ficou de fora. */
    @Test
    void insuficienteSoTemOMinimo() {
        assertThat(Arrays.stream(Medicao.Insuficiente.class.getRecordComponents()).map(RecordComponent::getName))
                .containsExactly("minimoDeSessoes");
        assertThat(new Medicao.Insuficiente<Indicadores>(3)).hasToString("Insuficiente[minimoDeSessoes=3]");
    }

    @Test
    void disponivelEntregaOValor() {
        assertThat(new Medicao.Disponivel<>("valor").disponivel()).isEqualTo("valor");
    }

    @Test
    void insuficienteNaoTemValorParaEntregar() {
        assertThatThrownBy(() -> new Medicao.Insuficiente<String>(3).disponivel())
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("A medição não está disponível: há sessões de menos para mostrá-la");
    }

    @Test
    void valoresInvalidosSaoRecusados() {
        assertThatThrownBy(() -> new Medicao.Disponivel<>(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new Medicao.Insuficiente<>(0)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void gruposGuardamQuemSaoJuntoComAMedicao() {
        Medicao<Indicadores> insuficiente = new Medicao.Insuficiente<>(3);

        assertThat(new GrupoMedido(Recorte.VERSAO, 20, insuficiente).id()).isEqualTo(20);
        assertThat(new ComparacaoMedida(20, "8º ano", new Medicao.Insuficiente<>(3)).anoSerie()).isEqualTo("8º ano");
        assertThatThrownBy(() -> new GrupoMedido(null, 20, insuficiente)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new GrupoMedido(Recorte.VERSAO, 20, null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new ComparacaoMedida(20, null, new Medicao.Insuficiente<>(3)))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new ComparacaoMedida(20, "8º ano", null)).isInstanceOf(NullPointerException.class);
    }
}
