-- RF-27, RN-04: o quiz sugerido pela IA fica marcado para o curador conferir os fatos com as fontes, como o
-- cenário sugerido (cenario.sugerido_por_ia). A marca é do quiz da versão, e não do cenário: um cenário
-- criado do zero pode ter o quiz sugerido. Versões sem linha aqui têm o quiz escrito pelo autor.
--
-- Fica numa tabela própria, e não em cenario_versao, porque a versão aprovada é imutável (RN-08): o
-- ON DELETE SET NULL da retenção, ao apagar os metadados da geração (RNF-10), não conseguiria mudar a
-- linha da versão. Aqui, a referência fica vazia e a marca continua, como em cenario e caso_bloqueado.
CREATE TABLE quiz_sugerido_por_ia (
    cenario_versao_id   BIGINT      PRIMARY KEY REFERENCES cenario_versao (id),
    resposta_ia_meta_id BIGINT      REFERENCES resposta_ia_meta (id) ON DELETE SET NULL,
    criado_em           TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- A retenção apaga os metadados pelo id; sem o índice, cada exclusão percorreria a tabela.
CREATE INDEX ix_quiz_sugerido_por_ia_meta ON quiz_sugerido_por_ia (resposta_ia_meta_id);

-- Como o quiz da versão aprovada (RN-08), a marca dele não entra, não sai nem muda de versão. A retenção
-- continua podendo esvaziar a referência aos metadados, que não muda o que o curador aprovou.
CREATE FUNCTION impede_alterar_marca_do_quiz_aprovado() RETURNS trigger AS $$
DECLARE
    versao BIGINT;
BEGIN
    IF TG_OP = 'INSERT' THEN
        versao := NEW.cenario_versao_id;
    ELSE
        versao := OLD.cenario_versao_id;
    END IF;
    IF EXISTS (SELECT 1 FROM cenario_versao WHERE id = versao AND status = 'APROVADA')
       OR (TG_OP = 'UPDATE'
           AND EXISTS (SELECT 1 FROM cenario_versao WHERE id = NEW.cenario_versao_id AND status = 'APROVADA')) THEN
        RAISE EXCEPTION 'A marca do quiz da versão aprovada % é imutável (RN-08, RN-04)', versao
            USING ERRCODE = 'integrity_constraint_violation';
    END IF;
    IF TG_OP = 'DELETE' THEN
        RETURN OLD;
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER tg_quiz_sugerido_por_ia_imutavel
    BEFORE INSERT OR DELETE OR UPDATE OF cenario_versao_id ON quiz_sugerido_por_ia
    FOR EACH ROW
    EXECUTE FUNCTION impede_alterar_marca_do_quiz_aprovado();
