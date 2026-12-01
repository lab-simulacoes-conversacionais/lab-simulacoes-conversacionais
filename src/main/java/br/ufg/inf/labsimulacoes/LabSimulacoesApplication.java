package br.ufg.inf.labsimulacoes;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Aplicação do laboratório. O agendamento fica sempre ligado; cada tarefa agendada é um bean próprio que só existe
 * quando a propriedade dela a liga, e os testes as desligam.
 */
@SpringBootApplication
@EnableScheduling
public class LabSimulacoesApplication {

    public static void main(String[] args) {
        SpringApplication.run(LabSimulacoesApplication.class, args);
    }
}
