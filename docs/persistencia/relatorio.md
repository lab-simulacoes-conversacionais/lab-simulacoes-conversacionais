# Persistência de Dados

**Relatório de como o sistema guarda, protege e apaga os dados**

POC 2.3 · TEMA 09 · Versão 1.0 · 01/12/2026 · Grupo 03 · Laboratório de Simulações Conversacionais

Versão editável: [Google Docs](https://docs.google.com/document/d/16A7gJXrgxXPL7VVgRC3X_nMWC1QoDgln3rIo_DmPFAE/edit?usp=sharing) · Versão para entrega: [PDF](relatorio-persistencia.pdf)

## 1. Visão geral

O Laboratório de Simulações Conversacionais é uma aplicação web em que o professor conduz, em sala, uma conversa da turma com um personagem histórico ou científico interpretado por IA. Este relatório mostra **onde cada dado fica, por que fica ali e como o banco ajuda a manter as regras do sistema**.

A persistência usa três formas, cada uma para um tipo de dado:

- **PostgreSQL** é a fonte da verdade. Guarda cadastros, cenários, sessões, conversas e auditoria em tabelas relacionais, com JSONB onde o formato varia.
- **Redis** é o banco NoSQL de chave e valor. Guarda só o que precisa ser rápido e pode ser refeito: o estado da aula em andamento, o cache do catálogo BNCC e um contador de pedidos.
- **Arquivos versionados no Git** guardam o catálogo oficial da BNCC (JSON) e os textos dos prompts (Markdown).

Antes de escolher a tecnologia, o grupo respondeu duas perguntas para cada dado: **o que é e como se comporta** (quem escreve, quem lê, se muda, quanto tempo precisa existir, se é sensível) e **onde e em que formato fica melhor**. As seções seguintes mostram as respostas.

| Item | Quantidade | Observação |
|---|---|---|
| Tabelas | 26 | 25 do domínio e 1 do registro de eventos do Spring Modulith. |
| Migrations | 21 | Da E1 à E4, todas só adicionando estruturas. |
| Triggers | 11 | Imutabilidade, log só com inserção e conferência do quiz. |
| Índices | 30 | Únicos, parciais, compostos e por expressão. |
| Classes de teste com banco real | 98 | PostgreSQL 17 e Redis 7 em contêiner (Testcontainers). |

## 2. Onde cada dado fica

| Dado | Onde e formato | Por que |
|---|---|---|
| Cadastros, cenários, sessões, conversas, auditoria | PostgreSQL 17, tabelas relacionais | Muitas regras de integridade (chaves, únicos, CHECK), transações e consultas por várias colunas. |
| Conteúdo da versão do cenário | PostgreSQL, coluna `conteudo` em JSONB | Contexto, limites e fontes mudam de forma a cada entrega sem precisar de migration. O que filtra (componente, ano, status) fica em coluna. |
| Detalhes do log, parâmetros da IA, metadados copiados | PostgreSQL, JSONB | Estrutura variável por tipo de ação; só é lida inteira, nunca filtrada por campo. |
| Estado da aula em andamento | Redis, JSON em uma chave com validade | Lido a cada pergunta, precisa ser rápido e some sozinho depois da aula (RNF-04). |
| Buscas no catálogo BNCC | Redis, cache do Spring | Dado de referência consultado a cada busca e que só muda quando o importador roda. |
| Pedidos de sugestão por professor | Redis, contador com janela de 1 h | Cada pedido gasta tokens: no máximo 10 por hora (RNF-13). |
| Catálogo oficial da BNCC | Arquivo JSON no repositório | Importado para `habilidade_bncc` a cada subida, sem duplicar (RF-05). |
| Textos dos prompts | Arquivos Markdown versionados | Cada resposta da IA grava a versão do prompt usada (RNF-10, RNF-11). |
| Eventos entre módulos | PostgreSQL, `event_publication` | O evento fica guardado até o ouvinte terminar e é entregue de novo se a aplicação cair. |
| Base dos indicadores do painel de métricas | PostgreSQL, tabelas `metrica_*` do módulo Métricas | Cópia, só com ids, números e datas, do que os indicadores precisam, recebida por eventos: sobrevive à exclusão das conversas (RN-33) e não depende do esquema dos outros módulos. |
| Relatórios CSV e PDF | Não são guardados | Gerados na hora; só a exportação entra no log. |

### O que não é guardado

**Nenhum dado de estudante** (RNF-01). A turma é só escola, ano, turno e rótulo, sem lista de alunos (RN-32). A pergunta é gravada com autoria genérica "Turma" (RN-11). Antes de gravar ou enviar à IA, o texto passa por um bloqueio de e-mail, telefone, CPF e endereço; se encontrar um desses padrões, nada é gravado (RN-13).

### Se o Redis cair

Nenhum dado existe só no Redis: tudo pode ser refeito a partir do PostgreSQL. Por isso o Redis roda sem persistência em disco.

- **Estado da aula:** a leitura que falha devolve vazio e o estado é refeito do banco; a gravação que falha apaga a chave, para a próxima leitura também refazer. A aula continua.
- **Cache da BNCC:** a busca vai direto ao banco. Em produção a aplicação só sobe depois que o Redis responde, porque a importação do catálogo limpa o cache ao terminar.
- **Contador de sugestões:** o pedido passa sem contar e o aviso fica no log.

## 3. Modelo de dados

O diagrama mostra as tabelas agrupadas pelos seis módulos do sistema (RNF-11). Cada caixa traz a chave primária, as chaves estrangeiras e as colunas mais importantes.

![Diagrama entidade-relacionamento](modelo-de-dados.png)

*Figura 1. Diagrama entidade-relacionamento. O pé de galinha fica do lado "muitos". As linhas tracejadas são referências com `ON DELETE SET NULL`, que sobrevivem à exclusão das conversas. As referências de curador, aprovador e autor da versão a `usuario` foram omitidas para o diagrama ficar legível.*

### Decisões do modelo

- **Cenário e versão separados.** `cenario` guarda a identidade e o status; `cenario_versao` guarda uma cópia completa de cada versão. A sessão aponta sempre para a versão usada na aula, nunca para o cenário genérico. Como as duas tabelas se referenciam (a versão vigente), a chave estrangeira de `cenario` foi criada depois, com `ALTER TABLE`.
- **Metadados da IA fora da mensagem.** É a `mensagem` que aponta para `resposta_ia_meta`, e não o contrário. Assim o módulo de IA não depende do módulo de sessões, e os tokens e o custo continuam depois que as conversas são apagadas.
- **Cópias de propósito.** A sinalização e o caso bloqueado copiam a pergunta e a resposta, para a evidência da triagem não sumir com a retenção. `sinalizacao_do_cenario` é a cópia, só com ids e códigos, que o módulo Cenários usa para decidir a suspensão sem ler a tabela da Auditoria.
- **Contadores na sessão.** Ao encerrar, a sessão grava perguntas, respostas, duração e tempo em pausa. As métricas usam esses números e continuam certas depois que as mensagens são apagadas.
- **Tabelas próprias de Métricas.** `metrica_sessao`, `metrica_quiz`, `metrica_sinalizacao` e `metrica_versao` guardam o retrato de cada sessão encerrada, o resultado do quiz somado, a situação de cada sinalização e o cenário de cada versão aprovada. São alimentadas pelos eventos de Sessões, Auditoria e Cenários, sem chave estrangeira para as tabelas deles, e sem nenhuma coluna de pessoa (RN-31). Cada evento é gravado por upsert na chave, então a reentrega não conta duas vezes.
- **Chaves.** Tabelas com identidade própria usam `BIGINT GENERATED BY DEFAULT AS IDENTITY`. Tabelas de ligação usam chave composta (`usuario_perfil`, `versao_habilidade`, `resultado_quiz`). Datas usam `TIMESTAMPTZ`.

## 4. Regras garantidas pelo banco

O domínio da aplicação confere cada regra antes de gravar. Quando a regra cabe em uma restrição, o banco a repete, como segunda barreira: assim nem um bug nem um comando manual deixam o dado inválido.

| Regra | Como o banco garante | Requisito |
|---|---|---|
| Versão aprovada não muda | Trigger `BEFORE UPDATE OR DELETE` que recusa a linha com status APROVADA. O mesmo vale para o checklist e o quiz da versão aprovada. | RN-08 |
| Uma aula em andamento por turma | Índice único parcial: `UNIQUE (turma_id) WHERE status = 'EM_ANDAMENTO'`. | RN-10 |
| Log de auditoria só com inserção | Triggers que recusam `UPDATE`, `DELETE` e `TRUNCATE`, para qualquer usuário do banco. Cada linha guarda um hash encadeado com a anterior. | RN-35 |
| Turma e e-mail sem diferenciar maiúsculas | Índices únicos por expressão com `lower(...)`: "8º A" e "8º a" são a mesma turma. | RN-32 |
| Quiz com 4 alternativas e 1 correta | Índice único parcial `WHERE correta` e trigger de restrição adiado para o fim da transação (`DEFERRABLE INITIALLY DEFERRED`). | RN-26 |
| Aprovação com responsável | `CHECK`: a versão APROVADA precisa de quem aprovou e quando. | RN-05 |
| Checklist completo | `CHECK` nos quatro itens e em pelo menos 5 perguntas de teste. | RN-06 |
| Estados coerentes da sessão | `CHECK`: pausada tem motivo, encerrada tem data, nota de 1 a 5 só na encerrada. Na versão, a duração prevista fica entre 10 e 30 minutos. | RN-17, RN-28 |
| Resultado do quiz da aula certa | Trigger: a alternativa precisa ser do quiz da versão com que a sessão começou. | RF-28 |
| Triagem coerente | `CHECK`: a pendente não tem triagem; a triada tem quem e quando; só a confirmada tem gravidade final. | RN-22 |
| Sem duplicar por reprocessamento | Únicos em `caso_bloqueado (sessao_id, ocorrido_em)`, `sinalizacao_do_cenario.sinalizacao_id` e `alerta_custo_diario.dia`; chave de cada tabela `metrica_*`. | RNF-13 |
| Base das métricas coerente | `CHECK` em `metrica_*`: nota de 1 a 5 ou nula; os quatro contadores juntos ou nenhum, não negativos; acertos até as respostas e respostas até presentes × questões; só a sinalização confirmada tem gravidade final, e só a triada tem data da triagem. | RN-27, RN-28, RN-29 |

`V20261106_1100__esquema_base_e1.sql`

```sql
-- RN-10: cada turma tem no máximo uma sessão em andamento.
CREATE UNIQUE INDEX uq_sessao_em_andamento_por_turma
    ON sessao (turma_id) WHERE status = 'EM_ANDAMENTO';

CREATE FUNCTION impede_alterar_versao_aprovada() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION 'A versão aprovada % é imutável (RN-08)', OLD.id
        USING ERRCODE = 'integrity_constraint_violation';
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER tg_cenario_versao_imutavel
    BEFORE UPDATE OR DELETE ON cenario_versao
    FOR EACH ROW
    WHEN (OLD.status = 'APROVADA')
    EXECUTE FUNCTION impede_alterar_versao_aprovada();
```

### O que fica só na aplicação

Algumas regras ficam no domínio e nos testes, e não no banco, de propósito:

- **Soma das respostas do quiz até o número de presentes** (RN-27): depende de várias linhas e de outra tabela.
- **Mínimo de 3 questões no quiz** (RN-26): um trigger na aprovação faria a imagem anterior parar de aprovar cenários depois de uma reversão (RNF-12).
- **Limite de 500 caracteres na justificativa:** muda sem migration.
- **Status sem CHECK em `sinalizacao` e `caso_bloqueado` na criação:** os outros valores vieram com a triagem, e uma restrição antiga exigiria removê-la, o que as migrations não fazem.

## 5. Redis: banco NoSQL de chave e valor

O Redis entra porque três casos pedem **acesso por chave, baixa latência e expiração automática**, e nenhum deles precisa de integridade referencial ou de histórico.

| Chave | Conteúdo | Validade | Uso |
|---|---|---|---|
| `sessao:<id>:estado` | JSON com status, motivo da pausa, perguntas feitas, início, tempo em pausa, ponto de reinício e últimas mensagens. | 6 h, renovada a cada gravação | Retomar a tela da projeção e conferir os limites da aula (RF-20, RNF-04). |
| `habilidades-bncc::<filtro>` | Lista de habilidades de uma busca. | 24 h; o importador limpa tudo | Busca da BNCC ao criar cenário (RF-05). |
| `sugestao:<id>:pedidos` | Contador de pedidos do professor. | 1 h (a janela) | Limite de 10 sugestões por hora (RNF-13). |

- **Formato separado do domínio.** O JSON é gravado por uma classe própria (`EstadoJson`). Renomear um campo do domínio não deixa ilegíveis as chaves já gravadas, e campos novos aceitam nulo nas chaves antigas.
- **Gravação depois do commit.** O estado só vai para o Redis quando a transação do PostgreSQL é confirmada. Se o banco desfizer a operação, a tela não mostra um estado que não existe.
- **Contador atômico.** O incremento e a validade vão em um script Lua só. Com dois comandos separados, a chave podia vencer entre um e outro e ficar sem validade, bloqueando o professor para sempre.

`sessoes/infraestrutura/EstadosNoRedis.java (resumido)`

```java
static String chave(long sessaoId) {
    return "sessao:" + sessaoId + ":estado";
}

private void gravarAgora(EstadoDaSessao estado) {
    String chave = chave(estado.sessaoId());
    try {
        String valor = json.writeValueAsString(EstadoJson.de(estado));
        redis.opsForValue().set(chave, valor, validade);      // validade: 6 h
    } catch (JsonProcessingException | RuntimeException e) {
        LOG.warn("Não deu para gravar o estado da sessão {} no Redis", estado.sessaoId(), e);
        apagarSemFalhar(chave);            // a próxima leitura refaz do banco
    }
}
```

## 6. Acesso aos dados na aplicação

O domínio não conhece banco nem framework: cada módulo declara uma interface (porta) no domínio, e a implementação fica na camada de infraestrutura. O grupo usou duas formas de acesso:

| Forma | Onde | Por que |
|---|---|---|
| JPA / Hibernate | Acesso: `usuario` e `turma`, com entidades e Spring Data (`JpaRepository`). | Cadastro simples, de ler e gravar a linha inteira. |
| SQL direto (`JdbcTemplate`) | Os outros módulos: 16 classes, como `CenariosJdbc` e `SessoesJdbc`. | `cenario` e `cenario_versao` se referenciam em ciclo e o cenário é lido com só uma versão; o estado da sessão soma eventos e corta mensagens pelo reinício. Em JPA essas consultas virariam SQL de qualquer jeito. |

O esquema é só do Flyway: o Hibernate apenas confere se as entidades batem com as tabelas (`spring.jpa.hibernate.ddl-auto=validate`) e nunca altera nada.

### Transações e concorrência

- **Trava da linha (`SELECT ... FOR UPDATE`)** ao mudar uma sessão, um cenário ou uma sinalização. Exemplo: a resposta da IA que chega depois de o professor encerrar a aula só é gravada com a sessão travada, e soma 1 no contador de respostas.
- **Trava consultiva (`pg_try_advisory_xact_lock`)** no job de retenção, para duas instâncias não apagarem ao mesmo tempo. Ela sai sozinha no fim da transação, mesmo se a aplicação cair.
- **Savepoint por sessão** na retenção: a falha em uma sessão desfaz só o que foi feito nela, e as outras seguem.
- **Trava do log** antes de inserir: o hash de cada linha depende do hash da anterior, então duas gravações ao mesmo tempo não podem ler a mesma "última linha".
- **Eventos na mesma transação:** o Spring Modulith grava o evento de domínio em `event_publication` junto com a mudança. Se o ouvinte falhar, o evento é entregue de novo quando a aplicação reinicia.

## 7. Versionamento do esquema com Flyway

Cada entrega trouxe migrations novas, aplicadas automaticamente quando a aplicação sobe. As regras do grupo:

1. **Nome com data e hora:** `V20261110_1430__descricao.sql`. Duas branches nunca criam o mesmo número, e `spring.flyway.out-of-order=true` aplica a migration de uma branch que foi mesclada depois.
2. **Migration aplicada não muda:** para corrigir algo, cria-se uma nova.
3. **Só adicionar estruturas:** nada de `DROP`, `RENAME` ou `ALTER COLUMN`, e coluna nova precisa aceitar nulo ou ter valor padrão. Assim a versão anterior da aplicação continua funcionando no banco mais novo, e reverter é só trocar a imagem (RNF-12). A imagem anterior ignora as migrations que não conhece (`ignore-migration-patterns=*:future`).

Exemplo de refatoração sem remover nada: a turma precisava ser única **sem diferenciar maiúsculas**. Em vez de trocar o `uq_turma`, a migration acrescentou um índice novo e manteve o antigo.

`V20261109_1700__indice_unico_turma_sem_diferenciar_caixa.sql`

```sql
-- RN-32: "8º A" e "8º a" são a mesma turma. O uq_turma diferencia maiúsculas e minúsculas,
-- então este índice acrescenta a mesma regra sem diferenciá-las. O uq_turma fica.
CREATE UNIQUE INDEX uq_turma_sem_caixa
    ON turma (lower(escola), lower(ano_serie), lower(turno), lower(rotulo));
```

| Entrega | Migrations | O que adicionaram |
|---|---|---|
| E1 (até 13/11) | 6 | Esquema base (14 tabelas, triggers do log e da versão), registro de eventos, turma sem diferenciar caixa, limite de perguntas na sessão, pergunta bloqueada e caso bloqueado. |
| E2 (até 20/11) | 4 | Cenário sugerido por IA, perguntas de teste do curador, consumo da IA e alerta de custo diário, checklist de curadoria. |
| E3 (até 26/11) | 3 | Índices compostos para a consulta paginada do log, sinalização e triagem. |
| E4 (até 03/12) | 8 | Cópia da sinalização em Cenários, quiz (questões e alternativas), engajamento só na sessão encerrada, resultado do quiz, quiz sugerido por IA, registro do job de retenção, tabelas das métricas e o backfill delas (só `INSERT … SELECT … ON CONFLICT DO NOTHING`). |

O teste `MigrationsTest` falha o build se alguma migration tiver comando destrutivo, e confere que a imagem anterior sobe em um banco com migrations mais novas.

## 8. Retenção e privacidade

As conversas ficam guardadas até **90 dias depois do fim da POC** e então são apagadas (RN-33). Um job agendado roda todo dia às 3h e, depois do prazo, faz tudo em uma transação só:

1. trava a execução, para duas instâncias não rodarem juntas;
2. encerra as sessões esquecidas abertas há mais de 6 h sem nenhum registro;
3. calcula os contadores das sessões encerradas que ainda não os têm, a partir das mensagens e dos eventos;
4. apaga as mensagens das sessões encerradas, com contadores e paradas há mais de 6 h (para uma resposta da IA ainda chegando não ser gravada sem a pergunta);
5. grava a execução em `execucao_retencao`: quando rodou, o fim da POC usado, sessões encerradas, contadores calculados, mensagens apagadas e sessões com falha (RNF-15).

`sessoes/infraestrutura/ExclusaoDasConversasJdbc.java`

```sql
DELETE FROM mensagem
WHERE sessao_id = ?
  AND EXISTS (SELECT 1 FROM sessao s
              WHERE s.id = mensagem.sessao_id AND s.status = 'ENCERRADA'
                AND perguntas_turma IS NOT NULL AND respostas_ia IS NOT NULL
                AND duracao_efetiva_seg IS NOT NULL AND tempo_pausa_seg IS NOT NULL)
```

O `DELETE` confere de novo o status e os contadores, mesmo que a aplicação já tenha conferido antes.

### O que continua depois da exclusão

| Fica | Por que continua válido |
|---|---|
| Sessão, nota e contadores | As métricas usam os números gravados no encerramento, e não a contagem de mensagens. |
| Metadados das respostas da IA | A referência sai da mensagem para os metadados; tokens e custo continuam somando. |
| Sinalizações e casos bloqueados | Copiam a pergunta e a resposta; a referência à mensagem fica nula (`ON DELETE SET NULL`). |
| Resultado do quiz e eventos de pausa | Não têm texto da conversa e alimentam as métricas. |
| Versões dos cenários e log de auditoria | Nunca são apagados (RN-08, RN-35). |
| Tabelas `metrica_*` | Não têm texto da conversa nem chave estrangeira para ela; a taxa de erros usa os contadores das sessões. |

## 9. Testes de persistência

Os testes que tocam o banco usam **PostgreSQL 17 e Redis 7 reais**, nas mesmas versões do `docker-compose.yml`, com Testcontainers. Assim os triggers, os índices parciais e o JSONB são testados como rodam em produção, sem banco em memória.

`src/test/.../InfraestruturaDeTeste.java`

```java
@TestConfiguration(proxyBeanMethods = false)
public class InfraestruturaDeTeste {
    @Bean @ServiceConnection
    PostgreSQLContainer<?> postgres() {
        return new PostgreSQLContainer<>("postgres:17-alpine");
    }
    @Bean @ServiceConnection(name = "redis")
    GenericContainer<?> redis() {
        return new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);
    }
}
```

| Teste | O que confere |
|---|---|
| `EsquemaBaseTest` | As restrições do esquema base: e-mail único, uma aula em andamento por turma, motivo da pausa, nota de 1 a 5, versão aprovada que não muda nem é apagada, log que não é alterado, apagado nem esvaziado. |
| `MigrationsTest` | Nenhum comando destrutivo; a imagem anterior sobe em banco mais novo; migration de branch mesclada depois é aplicada. |
| `QuizNoBancoTest` | 4 alternativas e 1 correta, quiz da versão aprovada imutável. |
| `ExclusaoDasConversasJdbcTest` | A retenção apaga só as mensagens da sessão certa, mantém sessão, eventos e metadados, e o savepoint desfaz só o que falhou. |
| `RetencaoAposOPrazoTest` | Nada é apagado antes do prazo; depois dele, cada execução é registrada. |
| `EsquemaDasMetricasTest` | Cada CHECK das tabelas `metrica_*` recusa o valor inválido pelo nome da restrição, a chave recusa duplicado, não há chave estrangeira nem coluna de pessoa. |
| `BackfillDasMetricasTest` | Num banco novo, migrado até a versão anterior e com dados antigos, o backfill preenche as tabelas `metrica_*` com os valores certos, não sobrescreve o que veio de evento e, rodado de novo, não muda nada. |
| `MetricasDeUmaAulaTest` | Uma aula pelos casos de uso chega às métricas, e a taxa de erros não muda depois da exclusão das mensagens. |

`EsquemaBaseTest.java`

```java
@Test
void versaoAprovadaNaoPodeSerAlterada() {
    aprovarVersao();

    assertThatThrownBy(() -> jdbc.update("UPDATE cenario_versao SET titulo = 'Novo' WHERE id = ?", versao))
            .isInstanceOf(DataAccessException.class)
            .hasMessageContaining("RN-08");
}
```

## 10. Limitações e próximos passos

- **Backups:** os backups da máquina virtual ainda têm as conversas por alguns dias depois da exclusão (`BACKUP_RETENCAO_DIAS`).
- **Particionamento:** a tabela `mensagem` não é particionada por mês. Para o volume da POC, o índice por data basta; com mais escolas, apagar uma partição inteira seria mais barato.
- **Quiz nos cenários já aprovados:** a migration que cria uma versão em rascunho para cada cenário aprovado receber o quiz sobe junto com a tela de cadastro do quiz (issue #53).
- **Regras só na aplicação:** a soma das respostas até os presentes e o mínimo de 3 questões dependem dos testes automatizados, e não de uma restrição do banco.
- **Diagrama e PDF:** o diagrama (`modelo-de-dados.png`) e o `relatorio-persistencia.pdf` ainda não mostram as tabelas `metrica_*`.
- **Pessoas no registro de eventos:** `event_publication` guarda cada evento inteiro, inclusive o professor da sessão, quem sinalizou, quem triou e quem aprovou. As tabelas `metrica_*` não guardam nenhum deles (RN-31).
