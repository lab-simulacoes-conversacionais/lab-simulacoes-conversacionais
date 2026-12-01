-- RNF-15: sessões em que a retenção das conversas (RN-33) falhou numa execução. Cada sessão é conferida à parte,
-- e a que falha fica como estava, com as mensagens, sem impedir a exclusão das outras; a execução seguinte tenta
-- de novo. O erro vai para o log, e a contagem fica aqui, para a falha não passar despercebida.
ALTER TABLE execucao_retencao
    ADD COLUMN sessoes_com_falha INTEGER NOT NULL DEFAULT 0 CHECK (sessoes_com_falha >= 0);
