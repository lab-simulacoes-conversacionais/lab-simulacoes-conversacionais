package br.ufg.inf.labsimulacoes.metricas.aplicacao;

import br.ufg.inf.labsimulacoes.acesso.UsuarioLogado;
import br.ufg.inf.labsimulacoes.eventos.RelatorioExportado;
import br.ufg.inf.labsimulacoes.metricas.dominio.FormatoDoRelatorio;
import br.ufg.inf.labsimulacoes.metricas.dominio.GeradorDoRelatorio;
import br.ufg.inf.labsimulacoes.metricas.dominio.GrupoMedido;
import br.ufg.inf.labsimulacoes.metricas.dominio.PedidoDoRelatorio;
import br.ufg.inf.labsimulacoes.metricas.dominio.Relatorio;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.Collection;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/**
 * A exportação dos relatórios agregados em CSV e PDF (RF-32, RNF-14). O arquivo é gerado em memória, sob demanda, e
 * nunca é guardado: só a exportação fica registrada no log, pelo evento {@link RelatorioExportado} (RN-35).
 *
 * <p>Os números vêm da {@link ConsultaDasMetricas}, com as mesmas regras do painel: quem pode exportar o quê e a visão
 * restrita do professor, que deixa sem números o conjunto com sessões de menos. O relatório não aceita o recorte por
 * sessão ({@link PedidoDoRelatorio}).
 *
 * <p>O total, os grupos e a comparação são lidos numa transação só, em {@code REPEATABLE_READ}, para todo o arquivo
 * vir do mesmo retrato do banco. A transação não é só de leitura porque o registro de publicação do Spring Modulith
 * grava o evento nela; se ela for desfeita, o evento também some. O evento só é publicado depois que o arquivo foi
 * gerado, então uma exportação que falha não vai para o log.
 */
@Service
@Transactional(isolation = Isolation.REPEATABLE_READ)
public class ExportacaoDoRelatorio {

    private final ConsultaDasMetricas consulta;
    private final Map<FormatoDoRelatorio, GeradorDoRelatorio> geradores;
    private final UsuarioLogado usuario;
    private final ApplicationEventPublisher eventos;
    private final ZoneId fuso;

    /** @throws IllegalArgumentException se faltar o gerador de algum formato */
    ExportacaoDoRelatorio(
            ConsultaDasMetricas consulta,
            Collection<GeradorDoRelatorio> geradores,
            UsuarioLogado usuario,
            ApplicationEventPublisher eventos,
            @Value("${metricas.indicadores.fuso}") ZoneId fuso) {
        this.consulta = consulta;
        this.geradores = new EnumMap<>(FormatoDoRelatorio.class);
        geradores.forEach(gerador -> this.geradores.put(gerador.formato(), gerador));
        if (this.geradores.size() != FormatoDoRelatorio.values().length) {
            throw new IllegalArgumentException("Cada formato do relatório precisa de um gerador: " + this.geradores.keySet());
        }
        this.usuario = usuario;
        this.eventos = eventos;
        this.fuso = fuso;
    }

    /**
     * O arquivo do relatório pedido. Os filtros e os recortes seguem as regras da {@link ConsultaDasMetricas}: o
     * professor não filtra por sessão nem por turma, nem recorta por turma; o administrador não exporta.
     *
     * @throws org.springframework.security.access.AccessDeniedException se o perfil não puder ver o que foi pedido
     */
    @PreAuthorize("hasAnyRole('CURADOR', 'PROFESSOR')")
    public ArquivoDoRelatorio exportar(PedidoDoRelatorio pedido) {
        Objects.requireNonNull(pedido, "pedido");
        Instant agora = Instant.now();
        List<GrupoMedido> grupos = pedido.recorteEscolhido()
                .map(recorte -> consulta.porRecorte(recorte, pedido.filtro()))
                .orElse(List.of());
        var relatorio = new Relatorio(
                pedido,
                agora.atZone(fuso).toOffsetDateTime(),
                consulta.total(pedido.filtro()),
                grupos,
                consulta.comparacoes(pedido.filtro()));
        byte[] conteudo = geradores.get(pedido.formato()).gerar(relatorio);
        eventos.publishEvent(
                new RelatorioExportado(usuario.id(), pedido.formato().name(), pedido.filtrosParaOLog(), agora));
        return new ArquivoDoRelatorio(relatorio.nomeDoArquivo(), pedido.formato().tipoDeConteudo(), conteudo);
    }

    /**
     * O arquivo pronto para o download.
     *
     * @param tipoDeConteudo o tipo de mídia, como {@code application/pdf}
     */
    public record ArquivoDoRelatorio(String nome, String tipoDeConteudo, byte[] conteudo) {

        public ArquivoDoRelatorio {
            Objects.requireNonNull(nome, "nome");
            Objects.requireNonNull(tipoDeConteudo, "tipoDeConteudo");
            Objects.requireNonNull(conteudo, "conteudo");
        }

        /** Compara o conteúdo do arquivo byte a byte, e não pela referência do array. */
        @Override
        public boolean equals(Object outro) {
            return outro instanceof ArquivoDoRelatorio arquivo
                    && nome.equals(arquivo.nome)
                    && tipoDeConteudo.equals(arquivo.tipoDeConteudo)
                    && Arrays.equals(conteudo, arquivo.conteudo);
        }

        @Override
        public int hashCode() {
            return 31 * Objects.hash(nome, tipoDeConteudo) + Arrays.hashCode(conteudo);
        }

        /** Mostra só o tamanho do conteúdo, não os bytes. */
        @Override
        public String toString() {
            return "ArquivoDoRelatorio[nome=" + nome + ", tipoDeConteudo=" + tipoDeConteudo + ", bytes="
                    + conteudo.length + "]";
        }
    }
}
