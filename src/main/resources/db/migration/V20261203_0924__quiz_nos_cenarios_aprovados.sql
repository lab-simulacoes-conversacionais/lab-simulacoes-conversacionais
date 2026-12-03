-- RN-26: os cenários aprovados antes da E4 recebem o quiz em nova versão. A versão aprovada não muda
-- (RN-08), então cada cenário com versão vigente ganha uma versão nova em rascunho, cópia da vigente, para
-- o autor cadastrar o quiz e enviar à curadoria. A vigente continua valendo em sala até a nova ser aprovada.
--
-- Entram os cenários Aprovados e os Suspensos, que também têm versão vigente (RN-23b). Ficam de fora:
--   - o arquivado, que não volta à biblioteca (RN-09);
--   - o que já tem versão nova em rascunho ou em curadoria: o quiz entra nela, porque o envio e a aprovação
--     o exigem.
-- A versão nova é do autor do cenário, que é quem cria versões (Figura 3 dos requisitos).
WITH vigentes AS (
    SELECT c.id AS cenario_id, c.autor_id, v.id AS versao_id, v.numero, v.titulo, v.conteudo, v.componente,
           v.etapa, v.ano, v.faixa_etaria, v.duracao_prevista_min
    FROM cenario c
    JOIN cenario_versao v ON v.id = c.versao_vigente_id
    WHERE c.status IN ('APROVADO', 'SUSPENSO')
      AND NOT EXISTS (SELECT 1 FROM cenario_versao nova
                      WHERE nova.cenario_id = c.id AND nova.numero > v.numero)
),
novas AS (
    INSERT INTO cenario_versao (cenario_id, numero, status, titulo, conteudo, componente, etapa, ano,
                                faixa_etaria, duracao_prevista_min, criado_por_id)
    SELECT cenario_id, numero + 1, 'RASCUNHO', titulo, conteudo, componente, etapa, ano, faixa_etaria,
           duracao_prevista_min, autor_id
    FROM vigentes
    RETURNING id, cenario_id
)
INSERT INTO versao_habilidade (cenario_versao_id, habilidade_codigo)
SELECT novas.id, h.habilidade_codigo
FROM novas
JOIN vigentes ON vigentes.cenario_id = novas.cenario_id
JOIN versao_habilidade h ON h.cenario_versao_id = vigentes.versao_id;
