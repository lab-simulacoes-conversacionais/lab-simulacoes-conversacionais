package br.ufg.inf.labsimulacoes.cenarios.infraestrutura;

import br.ufg.inf.labsimulacoes.cenarios.dominio.ContagemNaJanela;
import br.ufg.inf.labsimulacoes.cenarios.dominio.PerguntasAoPersonagem;
import java.time.Duration;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

/**
 * Uma chave por usuário, {@code perguntas-ao-personagem:<id>}, com a contagem da janela atual, como a
 * dos pedidos de sugestão ({@link PedidosDeSugestaoNoRedis}). O incremento, a validade e a leitura do
 * tempo restante vão num script Lua só, que o Redis roda de forma atômica: se a chave não tem validade
 * (acabou de ser criada pelo incremento), ela recebe a da janela. Por ser atômico, pedidos ao mesmo tempo
 * recebem contagens diferentes, e só os que couberem no limite passam.
 *
 * <p>Falha do Redis não impede a pergunta: ela passa sem contar, e o aviso fica no log, para uma queda do
 * Redis não parar a aula.
 */
@Component
class PerguntasAoPersonagemNoRedis implements PerguntasAoPersonagem {

    private static final Logger LOG = LoggerFactory.getLogger(PerguntasAoPersonagemNoRedis.class);

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static final RedisScript<List<Long>> CONTAR = (RedisScript) RedisScript.of("""
            local perguntas = redis.call('INCR', KEYS[1])
            local restante = redis.call('TTL', KEYS[1])
            if restante == -1 then
              redis.call('EXPIRE', KEYS[1], ARGV[1])
              restante = tonumber(ARGV[1])
            end
            return {perguntas, restante}
            """, List.class);

    private final StringRedisTemplate redis;

    PerguntasAoPersonagemNoRedis(StringRedisTemplate redis) {
        this.redis = redis;
    }

    static String chave(long usuarioId) {
        return "perguntas-ao-personagem:" + usuarioId;
    }

    @Override
    public ContagemNaJanela registrar(long usuarioId, Duration janela) {
        try {
            List<Long> resultado = redis.execute(CONTAR, List.of(chave(usuarioId)), String.valueOf(janela.toSeconds()));
            if (resultado == null || resultado.size() != 2) {
                return new ContagemNaJanela(0, janela);
            }
            return new ContagemNaJanela(resultado.get(0), Duration.ofSeconds(Math.max(resultado.get(1), 0)));
        } catch (RuntimeException e) {
            LOG.warn("Não deu para contar a pergunta ao personagem do usuário {} no Redis", usuarioId, e);
            return new ContagemNaJanela(0, janela);
        }
    }
}
