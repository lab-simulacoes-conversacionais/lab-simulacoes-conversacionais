-- RF-29, RN-28: a participação da turma (engajamento, de 1 a 5) é registrada pelo professor ao encerrar a
-- sessão, então só a sessão encerrada pode tê-la. A nota é opcional: a encerrada sem ela continua valendo, e
-- fica fora das métricas. Nenhum código gravava engajamento antes desta migration, então as sessões que já
-- existem atendem à restrição.
--
-- Os contadores do encerramento (perguntas_turma, respostas_ia, duracao_efetiva_seg, tempo_pausa_seg) não têm
-- CHECK de preenchimento: a garantia de que a sessão encerrada os tem fica na aplicação, porque as sessões
-- encerradas antes do RF-29 não têm contadores, e o job de retenção os calcula quando faltarem (Stack, seção 6).
ALTER TABLE sessao
    ADD CONSTRAINT ck_sessao_engajamento_so_encerrada CHECK (engajamento IS NULL OR status = 'ENCERRADA');
