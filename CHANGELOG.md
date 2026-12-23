# Changelog — Impossibles-Observatory

Todas as entregas relevantes comprovadas deste projeto são registradas neste arquivo.

## [0.6.0] — 2026-12-23 (Pré-release técnica)
### Alterado / Consolidado
- Versão Maven consolidada de `0.1.0-SNAPSHOT` para `0.6.0`, harmonizada na interface JavaFX (`v0.6.0`), documentação e empacotamento local `jpackage --type app-image` Linux.
- Adicionado workflow mínimo de CI GitHub Actions (`.github/workflows/ci.yml`) para Java 21, Maven, SQLite e testes JavaFX sob Xvfb em Linux.
- Criadas release notes (`docs/releases/v0.6.0-notes.md`) e inventário de dependências e licenças (`docs/releases/v0.6.0-dependencies-licenses.md`).

## [0.6.0-IO-005-IO-006] — 2026-12-23
### Adicionado
- **IO-005 (Orquestração Local):** migração `V003__create_process_job.sql`, `JobCoordinator`, `ProcessRunnerPort`, `LocalProcessAdapter` (`ProcessBuilder` sem shell, drenagem dupla sem deadlock, limite de log, timeout e cancelamento cooperativo `SIGTERM`), `SqliteProcessJobRepository`, `PropertiesModuleConfigStore`, `ADR-0008` e aba **Operações & Jobs** na interface JavaFX.
- **IO-006 (Homologação Integrada):** validação ponta a ponta real **Herculoids-Capture (C++) → SpaceGhost-Spectrum (Python) → Impossibles-Observatory (Java)** cobrindo controle positivo, controle negativo, resultado inconclusivo, reprocessamento, comparação, backup/restauração consistente e geração de imagem local Linux via `jpackage 21.0.12` ([docs/homologation-IO-006.md](docs/homologation-IO-006.md)).

## [0.5.0-IO-004] — 2026-12-23
### Adicionado
- Comparação documental e visual lado a lado (A × B) de duas análises do catálogo (`SpectrumComparisonService`, `ComparisonModels` e aba `Comparação Lado a Lado (A × B)` na interface JavaFX), sem sobreposição e sem recálculo/normalização/interpolação.
- Avaliação explícita de compatibilidade de unidades (`dB` relativos vs. `normalized_iq_power_per_hz`), contratos (`spectrum/v1` vs. `analysis/1`), eixos, parâmetros de processamento (FFT, resolução, taxa de amostragem, janela, integração/`valid_windows`), apontamento (ressalva de indisponibilidade), estados `INCONCLUSIVE`/`FAILED`/`DEGRADED` e metadados ausentes.
- Sincronização explícita de eixo Y habilitada exclusivamente quando as unidades e contratos são compatíveis; proteção contra trocas rápidas (`activeComparisonRequestId`) e preservação integral de máscaras `is_valid`.
- `ADR-0007` documentando hardening pós-publicação (`V002`), histórico paginado (`IO-003`) e comparação lado a lado (`IO-004`).

## [0.4.0-IO-003] — 2026-12-23
### Adicionado
- Hardening de `IO-002.B`: migração `V002__add_ingestion_modality_and_provenance.sql` (separando `ingestion_modality` da origem declarada), protocolo `.pending-<txId>.tx` com verificação de PID vivo para recuperação pós-publicação após encerramento abrupto real, relato de pacotes não rastreados sem remoção automática e `CatalogHardeningTest`.
- Histórico de observações (`ObservationHistoryService`, `HistoryModels`): filtros combináveis (sessão, análise, origem, modalidade, contrato, estado operacional, resultado científico, período de importação), ordenação, paginação SQLite (`LIMIT`/`OFFSET`), painel de detalhes com datas distintas (aquisição, processamento, importação) e verificação individual de integridade dos artefatos (`OK`, `MISSING`, `TAMPERED`) sem exclusão definitiva.

## [0.3.0-IO-002.B] — 2026-12-23
### Adicionado
- Catálogo persistente local em SQLite (`org.xerial:sqlite-jdbc:3.47.1.0`) usando JDBC puro (`PreparedStatement`, `try-with-resources`), `PRAGMA foreign_keys = ON`, modo WAL e migrações SQL versionadas (`SqliteSchemaMigrator` + `V001__initial_catalog_schema.sql`).
- Modelo relacional (`observation_session`, `analysis_run`, `artifact_reference`, `schema_migrations`) suportando múltiplas análises por sessão, preservação de `analysis_id` do produtor em `analysis/1`, identidade local por SHA-256 em `spectrum/v1` sem fabricar `producer_analysis_id`, e preservação de análises finalizadas inconclusivas.
- Armazenamento físico configurável (`LocalArtifactStore`) preservando os bytes originais validados com staging isolado (`.observatory-staging-owner`), publicação atômica sem sobrescrita, proteção contra *path traversal*/symlinks e reconciliação segura na inicialização (`reconcileOnStartup`).
- Idempotência na reimportação (`DUPLICATE_IGNORED`), conflito explícito em `analysis_id` com conteúdo divergente (`CatalogConflictException`), arbitragem de importações concorrentes por constraints SQLite e detecção de artefatos ausentes ou adulterados sem apagar registros do catálogo (`CatalogIntegrityException`).
- Integração na interface JavaFX: menu **"Importar ao catálogo"** (`analysis/1` e `spectrum/v1`), painel lateral **"CATÁLOGO LOCAL"** com reabertura assíncrona verificada por SHA-256 e banners explícitos de status/duplicidade/conflito/erro.
- Documentação de arquitetura, modelo de dados, procedimento de backup consistente e `ADR-0006`.

## [0.2.0-IO-002.A] — 2026-12-23
### Adicionado
- Versionamento Git local inicializado com commit baseline preservando o estado homologado `IO-001.C` e `.gitignore` revisado para bancos locais, dados volumosos e arquivos sensíveis.
- Suporte completo ao pacote científico `analysis/1` produzido pelo `SpaceGhost-Spectrum` (`analysis-manifest.json`, `spectrum.csv`, `quality.json`, `candidates.json`), preservando compatibilidade integral com o contrato legado `spectrum/v1`.
- Validação de integridade criptográfica (`SHA-256` e `byte_count`) calculada diretamente sobre os bytes originais lidos em memória (sem reserialização e sem janela TOCTOU), proteção contra *path traversal* e links simbólicos, rejeição de arquivos parciais/operacionais (`.ops`) e limites explícitos de leitura.
- Ação explícita **"Abrir análise (analysis/1)"** na interface JavaFX com exibição separada de estado operacional e resultado científico, proveniência, qualidade/alertas, candidatos, diferenciação estrita entre potência relativa (`dB`) e PSD linear (`normalized_iq_power_per_hz`), e respeito visual às máscaras `is_valid` sem conectar artificialmente regiões inválidas.
- Documentação de arquitetura atualizada, `CHANGELOG.md`, `ADR-0005` (estratégia dual `spectrum/v1` + `analysis/1` e preservação do pacote `com.hydra21.observatory`) e desmembramento do backlog `IO-002` em `IO-002.A` e `IO-002.B`.

## [0.1.2-IO-001.C] — 2026-12-22
### Alterado
- Harmonização definitiva do contrato `spectrum/v1` com o `SpaceGhost-Spectrum`: `SourceKind` alinhado a `synthetic` ("Sintético") e `file_iq` ("Arquivo I/Q processado"), removendo `observed` sem alias silencioso.
- Validação dimensional alinhada ao produtor (`offset_hz.size() == power_db_relative.size() == fft_size`).
- Adoção formal do padrão de Javadoc e comentários técnicos curtos em português do Brasil no `AGENTS.md`.
- Homologação completa com saídas reais SG-001 e SG-002 (`docs/homologation-IO-001C.md`, `ADR-0004`, 31 testes aprovados).

## [0.1.1-IO-001.V] — 2026-12-22
### Adicionado
- Homologação inicial e auditoria de interoperabilidade somente leitura com o `SpaceGhost-Spectrum` (`docs/homologation-IO-001V.md`).
- Proteção contra condições de corrida em troca rápida de arquivos (`activeRequestId` e cancelamento de `Task` obsoleta em `MainController`).
- Suíte de testes de interface JavaFX sob Xvfb (`MainControllerUiTest`).

## [0.1.0-IO-001] — 2026-12-22
### Adicionado
- Primeira aplicação desktop JavaFX offline (Java 21, JavaFX 21.0.5, Maven, Jackson 2.18.2, JUnit 5) em arquitetura em 4 camadas (`domain`, `application`, `infrastructure`, `presentation`) com FXML e CSS.
- Visualização de espectros locais `spectrum/v1` com leitura assíncrona fora da JavaFX Application Thread, limpeza segura da tela em caso de erro, diferenciação visual de origem e marcação preliminar de candidato sem confirmação física de hidrogênio.
- Documentação inicial (`README.md`, `AGENTS.md`, `docs/architecture.md`, `docs/acceptance-and-backlog.md`, `ADR-0001` a `ADR-0003`, `schemas/spectrum-v1.schema.json` e fixtures sintéticas).
