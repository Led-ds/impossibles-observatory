# Critérios de Aceite e Backlog — Impossibles-Observatory

## Critérios de Aceite — Entregas Concluídas (`IO-001`, `IO-001.V`, `IO-001.C`, `IO-002.A`)

| ID | Critério | Verificação |
|---|---|---|
| AC-01 | Compilar e executar o projeto via Maven (`mvn clean test`, `mvn javafx:run`). | Build Maven com JDK 21 e JavaFX 21.0.5 |
| AC-02 | Abrir espectro `spectrum/v1` válido com candidato e exibir gráfico (X: frequência relativa em Hz; Y: potência relativa em dB), metadados e marcação preliminar sem confirmação de hidrogênio. | Testes JUnit + validação GUI sob Xvfb |
| AC-03 | Abrir espectro `spectrum/v1` sem candidato e sem frequência central exibindo `"Sem candidato"` e `"Não informada"`. | Testes JUnit + validação GUI sob Xvfb |
| AC-04 | Diferenciar visualmente `"Sintético"` (`synthetic`) de `"Arquivo I/Q processado"` (`file_iq`), rejeitando origens desconhecidas (incluindo `"observed"`). | Badge e série nomeada na UI + testes de domínio/infra/GUI |
| AC-05 | Rejeitar JSON malformado, versão incompatível e listas com dimensões incompatíveis entre si ou com `fft_size`. | `SpectrumValidatorTest`, `JsonSpectrumRepositoryTest` |
| AC-06 | Ao falhar leitura/validação na UI, exibir erro claro e limpar gráfico e metadados anteriores. | `MainControllerUiTest` |
| AC-07 | Executar leitura/validação fora da JavaFX Application Thread com proteção contra sobrescrita em troca rápida de arquivos (inclusive entre `spectrum/v1` e `analysis/1`). | `MainController` (`activeRequestId` + cancelamento) + `MainControllerUiTest` |
| AC-08 | Importar e validar pacotes científicos `analysis/1` (`analysis-manifest.json`, `spectrum.csv`, `quality.json`, `candidates.json`) verificando `SHA-256` e `byte_count` sobre bytes originais, rejeitando *path traversal*, symlinks, artefatos ausentes/adulterados e arquivos operacionais/parciais. | `AnalysisPackageReaderTest`, `AnalysisPackageValidatorTest` |
| AC-09 | Exibir `analysis/1` na GUI com estados operacional e científico separados, proveniência, qualidade/alertas, candidatos (ou `INCONCLUSIVE`), unidade explícita `normalized_iq_power_per_hz` (sem conversão para dB) e respeito às máscaras `is_valid` sem ligar regiões inválidas. | `MainControllerUiTest` + evidências visuais sob Xvfb com pacotes reais SG-004.1/SG-004.2 |

## Backlog Estruturado

- **IO-001 — Visualizador Desktop (`spectrum/v1`):** **CONCLUÍDA**
- **IO-001.V — Homologação Inicial e Interoperabilidade:** **CONCLUÍDA**
- **IO-001.C — Harmonização do Contrato `spectrum/v1`:** **CONCLUÍDA**
- **IO-002.A — Versionamento Git Local + Suporte ao Contrato Científico `analysis/1` (sem SQLite):** **CONCLUÍDA**
- **IO-002.B — Catálogo Local e Persistência SQLite:** **CONCLUÍDA** (SQLite JDBC `3.47.1.0`, migrações `V001`/`V002`, `observation_session`, `analysis_run`, `artifact_reference`, `LocalArtifactStore` com staging, `.pending-*.tx` + PID e recuperação pós-publicação).
- **IO-003 — Histórico de Observações:** **CONCLUÍDA** (`ObservationHistoryService`, filtros combináveis, ordenação, paginação SQLite, datas distintas aquisição/processamento/importação e detalhes de integridade sem exclusão de evidências).
- **IO-004 — Comparação de Espectros (Lado a Lado):** **CONCLUÍDA** (`SpectrumComparisonService`, aba `Comparação Lado a Lado (A × B)`, verificação de compatibilidade de unidades/contratos/eixos/parâmetros, sincronização condicionada de eixo Y, preservação de máscaras e ressalvas explícitas).
- **IO-005 — Orquestração Local de Módulos (`JobCoordinator`):** **CONCLUÍDA** (`V003` `process_job`, `LocalProcessAdapter`, `PropertiesModuleConfigStore`, aba `Operações & Jobs`, `ADR-0008`, 70 testes aprovados).
- **IO-006 — Homologação Integrada e Empacotamento Desktop:** **CONCLUÍDA** (cadeia real C++ → Python → Java validada em [homologation-IO-006.md](homologation-IO-006.md), backup/restauração verificado e `jpackage --type app-image` validado em Linux `x86_64`).
