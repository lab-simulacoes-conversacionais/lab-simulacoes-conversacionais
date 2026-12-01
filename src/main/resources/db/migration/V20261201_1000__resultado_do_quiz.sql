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
