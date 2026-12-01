package br.ufg.inf.labsimulacoes.sessoes.aplicacao;

import br.ufg.inf.labsimulacoes.sessoes.dominio.ExclusaoDasConversas;
import br.ufg.inf.labsimulacoes.sessoes.dominio.ExecucaoDaRetencao;
import br.ufg.inf.labsimulacoes.sessoes.dominio.HistoricoDaSessao;
import br.ufg.inf.labsimulacoes.sessoes.dominio.PrazoDeRetencao;
import br.ufg.inf.labsimulacoes.sessoes.dominio.RegistroDoEncerramento;
import br.ufg.inf.labsimulacoes.sessoes.dominio.Sessoes;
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
 *   <li>calcula os contadores das sessões encerradas que estão sem eles, como as encerradas antes do RF-29, a partir
 *       das mensagens e dos eventos, que ainda existem (Stack, seção 6);
 *   <li>apaga as mensagens das sessões encerradas. As das sessões abertas ficam até elas serem encerradas e uma
 *       execução seguinte as apagar;
 *   <li>registra a execução em execucao_retencao, mesmo sem nada a apagar.
 * </ol>
 *
 * <p>A sessão, com a nota e os contadores, os eventos, os metadados das respostas, as sinalizações e as versões dos
 * cenários continuam. Se algo falhar, nada é apagado nem registrado, e a próxima execução tenta de novo.
 */
@Component
class RetencaoDasConversas {

    private static final Logger LOG = LoggerFactory.getLogger(RetencaoDasConversas.class);

    private final ExclusaoDasConversas exclusao;
    private final Sessoes sessoes;
    private final Optional<PrazoDeRetencao> prazo;

    /**
     * @param fimDaPoc o último dia da POC, no formato AAAA-MM-DD, ou vazio enquanto ele não estiver definido
     * @param fuso o fuso da escola, que decide em que dia cai cada execução
     * @throws IllegalStateException se o fim da POC não for uma data, para a aplicação não subir com ele errado
     */
    RetencaoDasConversas(
            ExclusaoDasConversas exclusao,
            Sessoes sessoes,
            @Value("${sessoes.retencao.fim-da-poc}") String fimDaPoc,
            @Value("${sessoes.retencao.fuso}") ZoneId fuso) {
        this.exclusao = exclusao;
        this.sessoes = sessoes;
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
        int calculados = 0;
        for (long sessaoId : exclusao.encerradasSemContadores()) {
            if (exclusao.completarContadores(sessaoId, contadoresRefeitos(sessaoId))) {
                calculados++;
            }
        }
        int apagadas = exclusao.apagarMensagensDasEncerradas();
        ExecucaoDaRetencao execucao = new ExecucaoDaRetencao(agora, vigente.fimDaPoc(), calculados, apagadas);
        exclusao.registrar(execucao);
        LOG.info("Retenção das conversas (RN-33): {} mensagens apagadas, contadores calculados em {} sessões",
                apagadas, calculados);
        return Optional.of(execucao);
    }

    private RegistroDoEncerramento contadoresRefeitos(long sessaoId) {
        // Só as perguntas e os eventos entram na conta; nenhuma mensagem precisa ser lida.
        HistoricoDaSessao historico = sessoes.historico(sessaoId, 0)
                .orElseThrow(() -> new IllegalStateException("A sessão " + sessaoId + " sumiu durante a retenção"));
        return RegistroDoEncerramento.refazer(historico, sessoes.contarRespostasDaIa(sessaoId));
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
