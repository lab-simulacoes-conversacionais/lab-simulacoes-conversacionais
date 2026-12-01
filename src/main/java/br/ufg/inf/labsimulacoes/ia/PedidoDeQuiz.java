package br.ufg.inf.labsimulacoes.ia;

import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * O que o adaptador precisa do rascunho do cenário para sugerir o quiz (RF-27). Quem chama copia os
 * campos do rascunho; o adaptador não depende do módulo de cenários. Os campos do roteiro são opcionais,
 * porque o rascunho pode estar incompleto, mas as habilidades não: cada questão avalia uma delas (RN-26).
 *
 * @param ano ano escolar, de 1 a 9
 * @param habilidades códigos BNCC do cenário, os únicos que as questões podem usar
 */
public record PedidoDeQuiz(
        String titulo,
        String personagem,
        String contexto,
        String componente,
        Integer ano,
        List<String> objetivos,
        List<String> habilidades,
        List<String> fontes) {

    public PedidoDeQuiz {
        titulo = Textos.obrigatorio(titulo, "título");
        personagem = Textos.opcional(personagem);
        contexto = Textos.opcional(contexto);
        componente = Textos.opcional(componente);
        objetivos = Textos.itens(objetivos);
        habilidades = Textos.itens(habilidades);
        if (habilidades.isEmpty()) {
            throw new IllegalArgumentException("O quiz precisa de ao menos uma habilidade BNCC do cenário");
        }
        fontes = Textos.itens(fontes);
    }

    /**
     * O texto livre do rascunho, numa linha por campo, para o bloqueio de dados pessoais conferir antes de
     * qualquer chamada (RN-13): título, personagem, contexto e objetivos. As fontes ficam de fora: são
     * citações, com ISBN, páginas e edições que os padrões confundem com telefone ou CPF, e no cenário
     * aprovado já vão ao provedor sem essa conferência, no prompt da fala.
     */
    public String textoParaConferir() {
        return Stream.concat(Stream.of(titulo, personagem, contexto), objetivos.stream())
                .filter(Objects::nonNull)
                .collect(Collectors.joining("\n"));
    }
}
