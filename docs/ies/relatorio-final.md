# Relatório final de Implantação e Entrega de Software

**Resumo das nove etapas do projeto final da disciplina, com o link para cada evidência**

POC 2.3 · TEMA 09 · IES, relatório final · Issue #124 · 07/12/2026 · Grupo 03 · Laboratório de Simulações Conversacionais

> O relatório completo, com os prints de cada etapa, é entregue em PDF. Esta página resume o que ele mostra e aponta onde está cada evidência no repositório.

Integrantes: Ana Luísa Pereira dos Santos, Isadora Yasmim da Silva, Júlia de Souza Nascimento e Verônica Ribeiro Oliveira Palmira. Disciplina: Implantação e Entrega de Software, 2026/2, professora Sofia Costa Paiva.

## 1. As nove etapas

| Etapa | O que foi feito | Evidência |
| --- | --- | --- |
| 1. GitHub e tag | Repositório público na organização do grupo, com releases de `v0.1.0` a `v1.1.0` | [Releases](https://github.com/lab-simulacoes-conversacionais/lab-simulacoes-conversacionais/releases) |
| 2. Leitura de código | Stepwise abstraction no fluxo da pergunta da turma; 7 itens de dívida técnica com arquivo e linha | [Leitura de código](leitura-de-codigo.md), #115, PR #139 |
| 3. Análise estática | SonarCloud na `main` antes das refatorações: 15 code smells e 2h42min de dívida | [Análise estática](analise-estatica.md), #122 |
| 4. Pipeline de CI/CD | GitHub Actions com build, testes, SonarCloud, imagem e deploy na AWS; Entrega Contínua | `.github/workflows/`, [Hospedagem](../operacao/hospedagem.md), PRs #60, #63 e #140 |
| 5. Refatoração | Um PR por técnica, com testes de caracterização antes de mexer | PRs #143, #144, #145 e #153 |
| 6. Pipeline a cada PR | `build-test`, `quebra-de-personagem` e SonarCloud como checks de todo pull request | Aba Checks de cada PR |
| 7. Comparação | Code smells do Java de 15 para 9 (−40%) e dívida de 2h42min para 2h00min | [Análise estática](analise-estatica.md), PR #159 |
| 8. Nova tag | `v1.0.0` (E4, com as refatorações), `v1.0.1` (front) e `v1.1.0` (E5), publicada no piloto | [Releases](https://github.com/lab-simulacoes-conversacionais/lab-simulacoes-conversacionais/releases) |
| 9. Observabilidade | Latência até a primeira frase e erros da IA no Prometheus, com dashboard no Grafana | [Observabilidade](observabilidade.md), #120 e #121 |

## 2. Refatorações

| PR | Issue | Técnica | Smell |
| --- | --- | --- | --- |
| #143 | #117 | Extrair Classe em `ChamadasAoProvedor.gerar` | Primitive Obsession e Duplicated Code |
| #144 | #118 | Extrair Método em `TriagemController` e `RevisaoDaConversaController` | `java:S3516` e `java:S1845` |
| #145 | #119 | Renomear Campo e Introduzir Objeto Parâmetro em cenários | `java:S1845` e lista longa de parâmetros |
| #153 | #116 | Extrair Fragmento e Extrair Função no front | Duplicated Code (217 para 100 linhas repetidas) |

## 3. Entrega Contínua

Cada merge na `main` passa pelos testes e pelo SonarCloud, gera a imagem e sobe sozinho na homologação. O piloto, usado em sala, só recebe uma versão por tag `v*` e com a aprovação de uma pessoa do grupo no Environment `piloto`, para nunca atualizar no meio de uma aula. Antes de cada deploy no piloto, a pipeline faz backup do banco, e o `rollback.yml` volta para a versão anterior.
