-- RNF-15: sessões abertas que a retenção das conversas (RN-33) encerrou numa execução. Depois do prazo, a sessão em
-- andamento ou pausada sem registro há algumas horas ficou esquecida: a retenção a encerra, sem a nota da
-- participação, e então apaga as mensagens dela.
ALTER TABLE execucao_retencao
    ADD COLUMN sessoes_encerradas INTEGER NOT NULL DEFAULT 0 CHECK (sessoes_encerradas >= 0);
