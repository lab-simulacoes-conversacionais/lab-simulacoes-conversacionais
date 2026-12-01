-- RF-28, RN-27: o resultado do quiz aplicado em sala. Só a contagem de respostas por alternativa; o número
-- de presentes fica na coluna sessao.presentes, que já existe. Nenhum dado de estudante (RNF-01).
--
-- A soma das respostas de uma questão não passa dos presentes (RN-27): a regra fica no domínio e nos testes,
-- como prevê a Stack (seção 6).
--
-- Fica guardado depois da exclusão das conversas, porque alimenta as métricas (RN-33, RF-31). A alternativa
-- é de uma versão aprovada, que não muda nem é apagada (RN-08), então a referência não se perde.
CREATE TABLE resultado_quiz (
    sessao_id      BIGINT      NOT NULL REFERENCES sessao (id),
    alternativa_id BIGINT      NOT NULL REFERENCES alternativa (id),
    quantidade     INTEGER     NOT NULL CHECK (quantidade >= 0),
    registrado_em  TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (sessao_id, alternativa_id)
);

-- As métricas partem da alternativa para saber se ela é a correta (RF-31).
CREATE INDEX ix_resultado_quiz_alternativa ON resultado_quiz (alternativa_id);

-- A alternativa precisa ser do quiz da versão com que a sessão começou: o quiz de outra versão, ou de outro
-- cenário, não diz nada sobre esta aula.
CREATE FUNCTION confere_alternativa_da_sessao() RETURNS trigger AS $$
BEGIN
    IF NOT EXISTS (
        SELECT 1
        FROM alternativa a
        JOIN questao q ON q.id = a.questao_id
        JOIN sessao s ON s.cenario_versao_id = q.cenario_versao_id
        WHERE a.id = NEW.alternativa_id AND s.id = NEW.sessao_id
    ) THEN
        RAISE EXCEPTION 'A alternativa % não é do quiz da versão da sessão % (RF-28)', NEW.alternativa_id, NEW.sessao_id
            USING ERRCODE = 'check_violation';
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER tg_resultado_quiz_da_versao
    BEFORE INSERT OR UPDATE OF sessao_id, alternativa_id ON resultado_quiz
    FOR EACH ROW
    EXECUTE FUNCTION confere_alternativa_da_sessao();

-- RN-27: os presentes da sessão nunca ficam abaixo das respostas já gravadas de uma questão, nem nulos
-- com resultado gravado. Sem isso, uma mudança em sessao.presentes por outro caminho deixaria o resultado
-- sem poder ser lido. A correção do professor apaga as contagens antes de gravar os presentes novos.
CREATE FUNCTION confere_presentes_do_quiz() RETURNS trigger AS $$
DECLARE
    maior_soma INTEGER;
BEGIN
    SELECT max(soma) INTO maior_soma
    FROM (
        SELECT sum(r.quantidade) AS soma
        FROM resultado_quiz r
        JOIN alternativa a ON a.id = r.alternativa_id
        WHERE r.sessao_id = NEW.id
        GROUP BY a.questao_id
    ) por_questao;
    IF maior_soma IS NOT NULL AND (NEW.presentes IS NULL OR NEW.presentes < maior_soma) THEN
        RAISE EXCEPTION 'A sessão % tem % respostas numa questão do quiz e não pode ficar com % presentes (RN-27)',
            NEW.id, maior_soma, NEW.presentes
            USING ERRCODE = 'check_violation';
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER tg_sessao_presentes_do_quiz
    BEFORE UPDATE OF presentes ON sessao
    FOR EACH ROW
    EXECUTE FUNCTION confere_presentes_do_quiz();
