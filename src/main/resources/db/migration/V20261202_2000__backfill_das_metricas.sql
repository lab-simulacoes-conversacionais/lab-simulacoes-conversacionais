-- RF-31: o que já existia antes dos ouvintes de Métricas entra nas tabelas metrica_*. Os ouvintes só recebem os
-- eventos publicados de agora em diante, e um evento publicado antes, sem ouvinte, não foi guardado no registro de
-- publicação: as sessões encerradas, os resultados do quiz, as sinalizações e as versões aprovadas que já existiam
-- só chegam às métricas por aqui.
--
-- Só INSERT ... SELECT, com ON CONFLICT DO NOTHING pela chave de cada tabela: uma linha que um ouvinte já gravou
-- não é sobrescrita, e rodar estes comandos de novo não muda nada. Cada valor é o que o evento correspondente
-- levaria, inclusive o momento que decide qual retrato vale, para um evento que chegue depois ser comparado com o
-- mesmo critério.
--
-- Fronteira de módulos: esta migration lê tabelas de Sessões, Cenários e Auditoria, como outras migrations já fazem
-- (o trigger de resultado_quiz junta sessao, questao e alternativa). A regra de módulos do Spring Modulith vale para
-- o código Java, que continua sem depender desses módulos; o banco é um só, e a migration roda uma vez, na subida.
--
-- Duplicação consciente: a regra "acerto = contagem da alternativa correta" também está em Sessões
-- (EventosDaSessao.quizRegistrado). Um teste confronta as duas contas para os mesmos dados.
--
-- RN-31: nenhuma coluna de pessoa é copiada: nem o professor da sessão, nem quem sinalizou, o perfil dele ou quem
-- triou, nem quem aprovou a versão.


-- Sessões encerradas, como o SessaoEncerrada: o momento do retrato é o encerramento. A sessão em andamento ou
-- pausada fica de fora; ela entra pelo evento, quando for encerrada. Sem a nota, entra com a nota nula (a consulta a
-- deixa fora, RN-28). Os quatro contadores entram juntos ou nenhum: a aplicação sempre os grava juntos, mas a tabela
-- sessao não tem CHECK para isso, e uma linha com algum nulo entra sem contadores, como a sessão antiga, em vez de
-- barrar a migration.
INSERT INTO metrica_sessao
    (sessao_id, versao_id, turma_id, tipo, engajamento, perguntas_turma, respostas_ia, duracao_efetiva_seg,
     tempo_pausa_seg, iniciada_em, encerrada_em, atualizado_em)
SELECT s.id,
       s.cenario_versao_id,
       s.turma_id,
       s.tipo,
       s.engajamento,
       CASE WHEN completos THEN s.perguntas_turma END,
       CASE WHEN completos THEN s.respostas_ia END,
       CASE WHEN completos THEN s.duracao_efetiva_seg END,
       CASE WHEN completos THEN s.tempo_pausa_seg END,
       s.iniciada_em,
       s.encerrada_em,
       s.encerrada_em
FROM sessao s,
     LATERAL (SELECT s.perguntas_turma IS NOT NULL AND s.respostas_ia IS NOT NULL
                     AND s.duracao_efetiva_seg IS NOT NULL AND s.tempo_pausa_seg IS NOT NULL AS completos) c
WHERE s.status = 'ENCERRADA'
ON CONFLICT (sessao_id) DO NOTHING;


-- Resultados do quiz, de sessões em qualquer estado, como o QuizRegistrado: a soma das questões aplicadas (as que
-- têm contagem), o acerto pela alternativa correta e o momento gravado com o resultado. As travas de resultado_quiz
-- e de sessao.presentes já garantem o RN-27; o HAVING só deixa de fora uma linha que, gravada por outro caminho,
-- barraria a migration nas CHECKs de metrica_quiz.
INSERT INTO metrica_quiz (sessao_id, presentes, questoes, respostas, acertos, registrado_em)
SELECT r.sessao_id,
       s.presentes,
       count(DISTINCT a.questao_id),
       sum(r.quantidade),
       COALESCE(sum(r.quantidade) FILTER (WHERE a.correta), 0),
       max(r.registrado_em)
FROM resultado_quiz r
JOIN alternativa a ON a.id = r.alternativa_id
JOIN sessao s ON s.id = r.sessao_id
GROUP BY r.sessao_id, s.presentes
HAVING s.presentes >= 1
   AND sum(r.quantidade) <= s.presentes::BIGINT * count(DISTINCT a.questao_id)
ON CONFLICT (sessao_id) DO NOTHING;


-- Sinalizações, como o registro e a triagem: a sessão (nula se a referência se perdeu), a versão, a situação e a
-- gravidade final, que é a que vale (RN-22). O momento da última mudança é o mais novo entre o registro e a triagem.
INSERT INTO metrica_sinalizacao
    (sinalizacao_id, sessao_id, versao_id, situacao, gravidade_final, registrada_em, triada_em, atualizado_em)
SELECT id,
       sessao_id,
       cenario_versao_id,
       status,
       gravidade_final,
       criada_em,
       triada_em,
       GREATEST(criada_em, triada_em)
FROM sinalizacao
ON CONFLICT (sinalizacao_id) DO NOTHING;


-- Versões que já foram aprovadas, como o CenarioAprovado. A versão aprovada não muda mais (RN-08): o status dela
-- continua APROVADA mesmo depois de outra versão ser aprovada, ou de o cenário ser suspenso ou arquivado, porque
-- esses estados são do cenário. Então status = 'APROVADA' é exatamente "já foi aprovada", e aprovado_em, que a CHECK
-- da tabela exige nesse status, é o momento da aprovação.
INSERT INTO metrica_versao (versao_id, cenario_id, atualizado_em)
SELECT id, cenario_id, aprovado_em
FROM cenario_versao
WHERE status = 'APROVADA'
ON CONFLICT (versao_id) DO NOTHING;
