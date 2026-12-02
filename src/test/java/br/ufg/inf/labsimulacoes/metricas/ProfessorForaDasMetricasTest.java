package br.ufg.inf.labsimulacoes.metricas;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import br.ufg.inf.labsimulacoes.eventos.SessaoEncerrada;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchRule;
import java.lang.reflect.RecordComponent;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * RN-31: os indicadores não ranqueiam professores, e o professor que vem nos eventos não entra em Métricas. As
 * tabelas são conferidas no EsquemaDasMetricasTest; aqui, o código: nenhuma classe de Métricas lê o professor do
 * evento, então ele não chega a uma tabela nem a um log, e nenhum tipo de Métricas tem um campo de pessoa.
 */
class ProfessorForaDasMetricasTest {

    private static final String METRICAS = "br.ufg.inf.labsimulacoes.metricas..";

    /** O mesmo padrão do EsquemaDasMetricasTest para as colunas. */
    private static final Pattern NOME_DE_PESSOA =
            Pattern.compile("(professor|docente|usuario|autor)", Pattern.CASE_INSENSITIVE);

    private static final ArchRule NAO_LE_O_PROFESSOR_DO_EVENTO = noClasses()
            .that().resideInAPackage(METRICAS)
            .should().callMethod(SessaoEncerrada.class, "professorId")
            .because("os indicadores não ranqueiam professores (RN-31)");

    private static final JavaClasses PRODUCAO = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages("br.ufg.inf.labsimulacoes.metricas");

    @Test
    void nenhumaClasseDeMetricasLeOProfessorDoEvento() {
        NAO_LE_O_PROFESSOR_DO_EVENTO.check(PRODUCAO);
    }

    /** Prova de que a regra detecta: uma classe deste pacote que lê o professor a faz falhar. */
    @Test
    void regraDetectaQuemLeOProfessor() {
        JavaClasses comLeitura = new ClassFileImporter().importClasses(OuvinteQueLeOProfessor.class);

        assertThatThrownBy(() -> NAO_LE_O_PROFESSOR_DO_EVENTO.check(comLeitura))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("professorId");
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

    /** Só para a prova da conferência. */
    record IndicadorComProfessor(long turmaId, long professorId) {}
}
