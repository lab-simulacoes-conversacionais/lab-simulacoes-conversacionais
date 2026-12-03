-- RF-31: as tabelas próprias do módulo Métricas (read model), alimentadas pelos eventos de Sessões, Auditoria e
-- Cenários. Elas guardam só ids, números, códigos fixos e datas (RNF-01) e sobrevivem à exclusão das conversas
-- (RN-33): a taxa de erros (RN-29) usa os contadores das sessões, e não as mensagens.
--
-- Sem chave estrangeira para tabelas de outros módulos: Métricas não depende do esquema deles, e a exclusão de
-- uma sessão ou de uma sinalização lá não pode apagar nem travar o indicador aqui. Por isso os ids são só números.
--
-- RN-31: nenhuma coluna de professor ou de qualquer usuário. Os indicadores são agregados por turma e não
-- ranqueiam professores; o professorId do evento SessaoEncerrada não é gravado.
--
-- Idempotência: os ouvintes gravam por upsert na chave natural, e a coluna atualizado_em (registrado_em, no
-- quiz) decide qual retrato vale quando o mesmo evento chega de novo ou fora de ordem.


-- Uma linha por sessão encerrada, com o tipo, a nota e os contadores do encerramento (RF-29, RN-28, RF-30).
--
-- Regra de idempotência: os contadores de uma sessão só crescem. A resposta da IA que chega depois do
-- encerramento soma uma, e a retenção preenche os contadores da sessão que não os tinha. Um retrato vale se
-- for mais novo, ou do mesmo instante sem diminuir nenhum contador; um contador preenchido nunca volta a nulo.
CREATE TABLE metrica_sessao (
    sessao_id           BIGINT      NOT NULL,
    versao_id           BIGINT      NOT NULL,
    turma_id            BIGINT      NOT NULL,
    tipo                TEXT        NOT NULL,
    engajamento         SMALLINT,
    perguntas_turma     INTEGER,
    respostas_ia        INTEGER,
    duracao_efetiva_seg INTEGER,
    tempo_pausa_seg     INTEGER,
    iniciada_em         TIMESTAMPTZ NOT NULL,
    encerrada_em        TIMESTAMPTZ NOT NULL,
    atualizado_em       TIMESTAMPTZ NOT NULL,
    CONSTRAINT pk_metrica_sessao PRIMARY KEY (sessao_id),
    -- RF-30: os mesmos valores de sessao.tipo e do evento.
    CONSTRAINT ck_metrica_sessao_tipo CHECK (tipo IN ('SIMULACAO', 'CONTROLE')),
    -- RN-28: a participação vai de 1 a 5; nula quando o professor não a registrou, e então a sessão fica fora
    -- dos indicadores.
    CONSTRAINT ck_metrica_sessao_engajamento CHECK (engajamento IS NULL OR engajamento BETWEEN 1 AND 5),
    -- RF-29: a sessão encerrada antes do RF-29 não tem contadores, e nada é estimado no lugar deles. Os quatro
    -- vêm juntos do mesmo encerramento: um registro pela metade faria o uso e a taxa de erros somarem bases
    -- diferentes.
    CONSTRAINT ck_metrica_sessao_contadores_juntos CHECK (
        (perguntas_turma IS NULL AND respostas_ia IS NULL AND duracao_efetiva_seg IS NULL AND tempo_pausa_seg IS NULL)
        OR (perguntas_turma IS NOT NULL AND respostas_ia IS NOT NULL AND duracao_efetiva_seg IS NOT NULL
            AND tempo_pausa_seg IS NOT NULL)),
    -- Contagens e tempos não são negativos; o domínio (ContadoresDaSessao) recusa o mesmo.
    CONSTRAINT ck_metrica_sessao_contadores_nao_negativos CHECK (
        perguntas_turma >= 0 AND respostas_ia >= 0 AND duracao_efetiva_seg >= 0 AND tempo_pausa_seg >= 0)
);

-- Os recortes por turma e por versão (e por cenário, pela versão) e o filtro do período, pelo encerramento.
CREATE INDEX ix_metrica_sessao_turma ON metrica_sessao (turma_id);
CREATE INDEX ix_metrica_sessao_versao ON metrica_sessao (versao_id);
CREATE INDEX ix_metrica_sessao_encerrada_em ON metrica_sessao (encerrada_em);


-- O resultado do quiz de uma sessão, já somado sobre as questões aplicadas (RF-28, RN-27). Pode chegar antes do
-- encerramento, porque o quiz é registrado em qualquer estado da sessão; só entra nos indicadores com a sessão em
-- metrica_sessao.
--
-- Regra de idempotência: aqui os valores NÃO só crescem. O professor corrige a contagem registrando de novo, e
-- a correção pode diminuir qualquer número: o registro mais novo (registrado_em) substitui o anterior inteiro.
CREATE TABLE metrica_quiz (
    sessao_id     BIGINT      NOT NULL,
    presentes     INTEGER     NOT NULL,
    questoes      INTEGER     NOT NULL,
    respostas     INTEGER     NOT NULL,
    acertos       INTEGER     NOT NULL,
    registrado_em TIMESTAMPTZ NOT NULL,
    CONSTRAINT pk_metrica_quiz PRIMARY KEY (sessao_id),
    -- RF-28: o quiz registrado tem ao menos um presente e uma questão aplicada.
    CONSTRAINT ck_metrica_quiz_presentes_e_questoes CHECK (presentes >= 1 AND questoes >= 1),
    -- O desempenho é acertos ÷ respostas: os acertos vão de zero às respostas.
    CONSTRAINT ck_metrica_quiz_acertos CHECK (respostas >= 0 AND acertos >= 0 AND acertos <= respostas),
    -- RN-27: cada questão tem no máximo uma resposta por presente.
    CONSTRAINT ck_metrica_quiz_respostas_ate_os_presentes CHECK (respostas::BIGINT <= presentes::BIGINT * questoes)
);


-- Uma linha por sinalização de resposta da IA (RF-23, RF-24), para a taxa de erros (RN-29). O registro e a
-- triagem chegam por eventos diferentes e em qualquer ordem: o registro traz a sessão, a triagem traz a
-- decisão. Por isso a sessão e o registro podem faltar enquanto só a triagem chegou.
--
-- Regra de idempotência: a triagem acontece uma vez só, e a sinalização não volta para pendente. O registro
-- preenche a sessão sem mudar a situação; a triagem preenche a situação, a gravidade final e triada_em.
CREATE TABLE metrica_sinalizacao (
    sinalizacao_id  BIGINT      NOT NULL,
    sessao_id       BIGINT,
    versao_id       BIGINT      NOT NULL,
    situacao        TEXT        NOT NULL,
    gravidade_final TEXT,
    registrada_em   TIMESTAMPTZ,
    triada_em       TIMESTAMPTZ,
    atualizado_em   TIMESTAMPTZ NOT NULL,
    CONSTRAINT pk_metrica_sinalizacao PRIMARY KEY (sinalizacao_id),
    -- RF-24: os mesmos valores de sinalizacao.status.
    CONSTRAINT ck_metrica_sinalizacao_situacao CHECK (situacao IN ('PENDENTE', 'CONFIRMADA', 'DESCARTADA')),
    -- RN-22: a gravidade final é dada na confirmação, com os mesmos valores de sinalizacao.gravidade_final. A
    -- RN-29 só conta a moderada e a grave, mas a leve também é guardada, para a regra ficar na consulta.
    CONSTRAINT ck_metrica_sinalizacao_gravidade CHECK (
        gravidade_final IS NULL OR gravidade_final IN ('LEVE', 'MODERADA', 'GRAVE')),
    -- Só a confirmada tem gravidade final; a pendente e a descartada não.
    CONSTRAINT ck_metrica_sinalizacao_gravidade_so_confirmada CHECK (
        (situacao = 'CONFIRMADA') = (gravidade_final IS NOT NULL)),
    -- A triada tem a data da triagem, e a pendente não.
    CONSTRAINT ck_metrica_sinalizacao_triagem CHECK ((situacao = 'PENDENTE') = (triada_em IS NULL))
);

-- As sinalizações entram nos indicadores pela sessão em que a resposta saiu.
CREATE INDEX ix_metrica_sinalizacao_sessao ON metrica_sinalizacao (sessao_id);


-- A versão aprovada de cada cenário, para o recorte por cenário: os eventos de Sessões e da Auditoria trazem só a
-- versão. A ligação não muda depois da aprovação.
CREATE TABLE metrica_versao (
    versao_id     BIGINT      NOT NULL,
    cenario_id    BIGINT      NOT NULL,
    atualizado_em TIMESTAMPTZ NOT NULL,
    CONSTRAINT pk_metrica_versao PRIMARY KEY (versao_id)
);
