package br.ufg.inf.labsimulacoes.sessoes.aplicacao;

import br.ufg.inf.labsimulacoes.sessoes.dominio.ExclusaoDasConversas;
import br.ufg.inf.labsimulacoes.sessoes.dominio.ExecucaoDaRetencao;
import br.ufg.inf.labsimulacoes.sessoes.dominio.PrazoDeRetencao;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.Objects;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Exclusão automática das conversas das sessões (RN-33, RNF-15). Roda agendada, sem login, então não é um caso de
 * uso com perfil, como a conferência do custo diário.
 *
 * <p>Enquanto o fim da POC não estiver definido ({@code sessoes.retencao.fim-da-poc}) ou o prazo do RN-33 não
 * tiver vencido, não faz nada nem registra a execução. Depois do prazo, numa transação só:
 *
 * <ol>
 *   <li>trava a retenção, para duas instâncias não rodarem juntas;
 *   <li>confere cada sessão aberta, e cada encerrada com mensagens ou sem os contadores ({@link RetencaoDaSessao}):
 *       encerra a sessão aberta que ficou esquecida, calcula os contadores que faltam, como os das encerradas antes do
 *       RF-29, a partir das mensagens e dos eventos, que ainda existem (Stack, seção 6), e apaga as mensagens quando o
 *       domínio libera. A sessão aberta usada há pouco fica como está, até ser encerrada ou ficar esquecida;
 *   <li>registra a execução em execucao_retencao, mesmo sem nada a apagar.
 * </ol>
 *
 * <p>A sessão, com a nota e os contadores, os eventos, os metadados das respostas, as sinalizações e as versões dos
 * cenários continuam. Se uma sessão falhar, ela fica como estava, o erro vai para o log, a falha entra na contagem da
 * execução, e as outras seguem; a próxima execução tenta de novo. Se o resto falhar, nada é apagado nem registrado.
 */
@Component
class RetencaoDasConversas {

    private static final Logger LOG = LoggerFactory.getLogger(RetencaoDasConversas.class);

    private final ExclusaoDasConversas exclusao;
    private final RetencaoDaSessao porSessao;
    private final Optional<PrazoDeRetencao> prazo;

    /**
     * @param fimDaPoc o último dia da POC, no formato AAAA-MM-DD, ou vazio enquanto ele não estiver definido
     * @param fuso o fuso da escola, que decide em que dia cai cada execução
     * @throws IllegalStateException se o fim da POC não for uma data, para a aplicação não subir com ele errado
     */
    RetencaoDasConversas(
            ExclusaoDasConversas exclusao,
            RetencaoDaSessao porSessao,
            @Value("${sessoes.retencao.fim-da-poc}") String fimDaPoc,
            @Value("${sessoes.retencao.fuso}") ZoneId fuso) {
        this.exclusao = exclusao;
        this.porSessao = porSessao;
        this.prazo = prazo(fimDaPoc, fuso);
    }

    /**
     * Executa a retenção com o prazo configurado.
     *
     * @return a execução registrada, ou vazio se o fim da POC não estiver definido, se o prazo ainda não venceu ou
     *     se outra instância estiver executando a retenção
     */
    @Transactional
    Optional<ExecucaoDaRetencao> executar(Instant agora) {
        if (prazo.isEmpty()) {
            LOG.info("Fim da POC não definido (sessoes.retencao.fim-da-poc): nenhuma conversa é apagada (RN-33)");
            return Optional.empty();
        }
        return executar(agora, prazo.get());
    }

    /** Executa a retenção com o prazo dado; os testes passam um prazo já vencido. */
    @Transactional
    Optional<ExecucaoDaRetencao> executar(Instant agora, PrazoDeRetencao vigente) {
        Objects.requireNonNull(agora, "agora");
        if (!vigente.vencidoEm(agora)) {
            LOG.debug("As conversas ficam guardadas até {} (RN-33)", vigente.ultimoDiaGuardado());
            return Optional.empty();
        }
        if (!exclusao.travarExecucao()) {
            LOG.info("Retenção das conversas já em execução em outra instância");
            return Optional.empty();
        }
        int encerradas = 0;
        int calculados = 0;
        int apagadas = 0;
        int falhas = 0;
        for (long sessaoId : exclusao.sessoesAConferir()) {
            try {
                RetencaoDaSessao.Desfecho desfecho = exclusao.isolado(() -> porSessao.conferir(sessaoId, agora));
                encerradas += desfecho.encerrada() ? 1 : 0;
                calculados += desfecho.contadoresCalculados() ? 1 : 0;
                apagadas += desfecho.mensagensApagadas();
            } catch (RuntimeException e) {
                falhas++;
                LOG.error("Retenção das conversas (RN-33): a sessão {} ficou como estava e volta na próxima execução",
                        sessaoId, e);
            }
        }
        ExecucaoDaRetencao execucao =
                new ExecucaoDaRetencao(agora, vigente.fimDaPoc(), encerradas, calculados, apagadas, falhas);
        exclusao.registrar(execucao);
        LOG.info("Retenção das conversas (RN-33): {} mensagens apagadas, {} sessões esquecidas encerradas, contadores "
                        + "calculados em {} sessões, {} sessões com falha", apagadas, encerradas, calculados, falhas);
        return Optional.of(execucao);
    }

    private static Optional<PrazoDeRetencao> prazo(String fimDaPoc, ZoneId fuso) {
        if (fimDaPoc == null || fimDaPoc.isBlank()) {
            return Optional.empty();
        }
        try {
            return Optional.of(new PrazoDeRetencao(LocalDate.parse(fimDaPoc.strip()), fuso));
        } catch (DateTimeParseException e) {
            throw new IllegalStateException(
                    "sessoes.retencao.fim-da-poc precisa ser uma data no formato AAAA-MM-DD, e veio '" + fimDaPoc + "'",
                    e);
        }
    }
}
