package br.ufg.inf.labsimulacoes.cenarios.infraestrutura;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import br.ufg.inf.labsimulacoes.InfraestruturaDeTeste;
import br.ufg.inf.labsimulacoes.cenarios.dominio.ContagemNaJanela;
import br.ufg.inf.labsimulacoes.cenarios.dominio.PerguntasAoPersonagem;
import java.time.Duration;
import java.util.concurrent.ThreadLocalRandom;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

/** Contagem das perguntas ao personagem no Redis real (RN-38). */
@SpringBootTest
@Import(InfraestruturaDeTeste.class)
class PerguntasAoPersonagemNoRedisTest {

    private static final Duration UMA_HORA = Duration.ofHours(1);

    @Autowired
    private PerguntasAoPersonagem perguntas;

    @Autowired
    private StringRedisTemplate redis;

    private long usuarioId;

    @BeforeEach
    void escolherUsuario() {
        usuarioId = ThreadLocalRandom.current().nextLong(1_000_000_000L, Long.MAX_VALUE);
    }

    @AfterEach
    void apagarChave() {
        redis.delete(PerguntasAoPersonagemNoRedis.chave(usuarioId));
    }

    @Test
    void cadaPerguntaSomaUm() {
        assertThat(perguntas.registrar(usuarioId, UMA_HORA).perguntas()).isEqualTo(1);
        assertThat(perguntas.registrar(usuarioId, UMA_HORA).perguntas()).isEqualTo(2);
        assertThat(perguntas.registrar(usuarioId, UMA_HORA).perguntas()).isEqualTo(3);
    }

    @Test
    void primeiraPerguntaAbreAJanelaInteira() {
        ContagemNaJanela contagem = perguntas.registrar(usuarioId, UMA_HORA);

        assertThat(contagem.restante()).isEqualTo(UMA_HORA);
        assertThat(redis.getExpire(PerguntasAoPersonagemNoRedis.chave(usuarioId))).isPositive().isLessThanOrEqualTo(3600);
    }

    @Test
    void cadaUsuarioTemAPropriaContagem() {
        perguntas.registrar(usuarioId, UMA_HORA);
        long outro = usuarioId - 1;
        try {
            assertThat(perguntas.registrar(outro, UMA_HORA).perguntas()).isEqualTo(1);
        } finally {
            redis.delete(PerguntasAoPersonagemNoRedis.chave(outro));
        }
    }

    /** A janela começa na primeira pergunta, e as seguintes não a estendem: o restante é o da chave. */
    @Test
    void perguntasSeguintesNaoEstendemAJanela() {
        perguntas.registrar(usuarioId, UMA_HORA);
        redis.expire(PerguntasAoPersonagemNoRedis.chave(usuarioId), Duration.ofMinutes(5));

        ContagemNaJanela contagem = perguntas.registrar(usuarioId, UMA_HORA);

        assertThat(contagem.perguntas()).isEqualTo(2);
        assertThat(contagem.restante()).isPositive().isLessThanOrEqualTo(Duration.ofMinutes(5));
        assertThat(redis.getExpire(PerguntasAoPersonagemNoRedis.chave(usuarioId))).isPositive().isLessThanOrEqualTo(300);
    }

    /** Se a chave existir sem validade, a próxima pergunta devolve a validade da janela. */
    @Test
    void contagemSemValidadeGanhaAValidadeDaJanela() {
        redis.opsForValue().set(PerguntasAoPersonagemNoRedis.chave(usuarioId), "10");

        ContagemNaJanela contagem = perguntas.registrar(usuarioId, UMA_HORA);

        assertThat(contagem.perguntas()).isEqualTo(11);
        assertThat(contagem.restante()).isEqualTo(UMA_HORA);
        assertThat(redis.getExpire(PerguntasAoPersonagemNoRedis.chave(usuarioId))).isPositive().isLessThanOrEqualTo(3600);
    }

    @Test
    void depoisDaJanelaAContagemRecomeca() {
        perguntas.registrar(usuarioId, UMA_HORA);
        perguntas.registrar(usuarioId, UMA_HORA);
        redis.delete(PerguntasAoPersonagemNoRedis.chave(usuarioId));

        assertThat(perguntas.registrar(usuarioId, UMA_HORA).perguntas()).isEqualTo(1);
    }

    /** Falha do Redis não para a aula: a pergunta passa sem contar. */
    @Test
    void falhaDoRedisDeixaAPerguntaPassar() {
        StringRedisTemplate foraDoAr = mock(StringRedisTemplate.class);
        when(foraDoAr.execute(any(RedisScript.class), anyList(), anyString()))
                .thenThrow(new RedisConnectionFailureException("fora do ar"));

        ContagemNaJanela contagem = new PerguntasAoPersonagemNoRedis(foraDoAr).registrar(usuarioId, UMA_HORA);

        assertThat(contagem.perguntas()).isZero();
        assertThat(contagem.restante()).isEqualTo(UMA_HORA);
    }

    @Test
    void respostaVaziaDoRedisDeixaAPerguntaPassar() {
        StringRedisTemplate semResposta = mock(StringRedisTemplate.class);
        when(semResposta.execute(any(RedisScript.class), anyList(), anyString())).thenReturn(null);

        assertThat(new PerguntasAoPersonagemNoRedis(semResposta).registrar(usuarioId, UMA_HORA).perguntas()).isZero();
    }
}
