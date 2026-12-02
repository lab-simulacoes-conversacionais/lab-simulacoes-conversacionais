package br.ufg.inf.labsimulacoes.metricas;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import br.ufg.inf.labsimulacoes.eventos.CenarioAprovado;
import br.ufg.inf.labsimulacoes.eventos.SessaoEncerrada;
import br.ufg.inf.labsimulacoes.eventos.SinalizacaoRegistrada;
import br.ufg.inf.labsimulacoes.eventos.SinalizacaoTriada;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchRule;
import java.lang.reflect.RecordComponent;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * RN-31: os indicadores não ranqueiam professores nem avaliam pessoas, e as pessoas que vêm nos eventos não entram
 * em Métricas. As tabelas são conferidas no EsquemaDasMetricasTest; aqui, o código: nenhuma classe de Métricas lê o
 * professor da sessão, quem sinalizou, quem triou, o perfil de quem sinalizou nem quem aprovou a versão do cenário,
 * então nada disso chega a uma
 * tabela nem a um log, e nenhum tipo de Métricas tem um campo de pessoa.
 */
class ProfessorForaDasMetricasTest {

    private static final String METRICAS = "br.ufg.inf.labsimulacoes.metricas..";

    /** O mesmo padrão do EsquemaDasMetricasTest para as colunas. */
    private static final Pattern NOME_DE_PESSOA =
            Pattern.compile("(professor|docente|usuario|autor)", Pattern.CASE_INSENSITIVE);

    private static final ArchRule NAO_LE_PESSOAS_DOS_EVENTOS = noClasses()
            .that().resideInAPackage(METRICAS)
            .should().callMethod(SessaoEncerrada.class, "professorId")
            .orShould().callMethod(SinalizacaoRegistrada.class, "sinalizadoPorId")
            .orShould().callMethod(SinalizacaoRegistrada.class, "perfil")
            .orShould().callMethod(SinalizacaoTriada.class, "triadaPorId")
            .orShould().callMethod(SinalizacaoTriada.class, "perfil")
            .orShould().callMethod(CenarioAprovado.class, "curadorId")
            .because("os indicadores não ranqueiam professores nem avaliam pessoas (RN-31)");

    private static final JavaClasses PRODUCAO = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages("br.ufg.inf.labsimulacoes.metricas");

    @Test
    void nenhumaClasseDeMetricasLeAsPessoasDosEventos() {
        NAO_LE_PESSOAS_DOS_EVENTOS.check(PRODUCAO);
    }

    /** Prova de que a regra detecta: uma classe deste pacote que lê o professor a faz falhar. */
    @Test
    void regraDetectaQuemLeOProfessor() {
        assertThatThrownBy(() -> NAO_LE_PESSOAS_DOS_EVENTOS.check(classes(OuvinteQueLeOProfessor.class)))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("SessaoEncerrada.professorId()");
    }

    /**
     * Prova de que a regra detecta cada pessoa dos eventos de sinalização e de aprovação: quem sinalizou, o perfil
     * dele, quem triou e quem aprovou.
     */
    @ParameterizedTest
    @CsvSource({
        "SinalizacaoRegistrada.sinalizadoPorId(), LeQuemSinalizou",
        "SinalizacaoRegistrada.perfil(), LeOPerfilNoRegistro",
        "SinalizacaoTriada.triadaPorId(), LeQuemTriou",
        "SinalizacaoTriada.perfil(), LeOPerfilNaTriagem",
        "CenarioAprovado.curadorId(), LeQuemAprovou"
    })
    void regraDetectaQuemLeAsPessoasDosOutrosEventos(String metodo, String classe) throws ClassNotFoundException {
        Class<?> leitura = Class.forName(ProfessorForaDasMetricasTest.class.getName() + "$" + classe);

        assertThatThrownBy(() -> NAO_LE_PESSOAS_DOS_EVENTOS.check(classes(leitura)))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining(metodo);
    }

    private static JavaClasses classes(Class<?> classe) {
        return new ClassFileImporter().importClasses(classe);
    }

    @Test
    void nenhumTipoDeMetricasTemCampoDePessoa() {
        List<Class<?>> registros = PRODUCAO.stream()
                .<Class<?>>map(classe -> classe.reflect())
                .filter(Class::isRecord)
                .toList();

        assertThat(registros).as("os records conferidos").isNotEmpty();
        assertThat(componentesDePessoa(registros)).isEmpty();
    }

    /** Prova de que a conferência detecta um componente de pessoa num record. */
    @Test
    void conferenciaDetectaUmComponenteDePessoa() {
        assertThat(componentesDePessoa(List.of(IndicadorComProfessor.class)))
                .containsExactly("IndicadorComProfessor.professorId");
    }

    private static List<String> componentesDePessoa(List<Class<?>> registros) {
        return registros.stream()
                .flatMap(registro -> Arrays.stream(registro.getRecordComponents())
                        .map(RecordComponent::getName)
                        .filter(nome -> NOME_DE_PESSOA.matcher(nome).find())
                        .map(nome -> registro.getSimpleName() + "." + nome))
                .toList();
    }

    /** Só para a prova da regra: lê o professor, como Métricas não pode ler. */
    static final class OuvinteQueLeOProfessor {

        long professor(SessaoEncerrada evento) {
            return evento.professorId();
        }
    }

    /** Só para a prova da regra: cada uma lê uma pessoa de uma sinalização, como Métricas não pode ler. */
    static final class LeQuemSinalizou {

        long pessoa(SinalizacaoRegistrada evento) {
            return evento.sinalizadoPorId();
        }
    }

    static final class LeOPerfilNoRegistro {

        String pessoa(SinalizacaoRegistrada evento) {
            return evento.perfil();
        }
    }

    static final class LeQuemTriou {

        long pessoa(SinalizacaoTriada evento) {
            return evento.triadaPorId();
        }
    }

    static final class LeOPerfilNaTriagem {

        String pessoa(SinalizacaoTriada evento) {
            return evento.perfil();
        }
    }

    static final class LeQuemAprovou {

        long pessoa(CenarioAprovado evento) {
            return evento.curadorId();
        }
    }

    /** Só para a prova da conferência. */
    record IndicadorComProfessor(long turmaId, long professorId) {}
}
