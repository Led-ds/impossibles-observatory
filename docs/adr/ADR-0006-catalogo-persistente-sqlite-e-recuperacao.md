# ADR-0006: Catálogo Persistente SQLite, Armazenamento Local de Artefatos e Recuperação de Falhas (IO-002.B)

- **Status:** Aceito
- **Data:** 2026-12-23
- **Incremento:** IO-002.B

## Contexto

Com o suporte aos contratos `spectrum/v1` e `analysis/1` consolidado em `IO-002.A`, o `Impossibles-Observatory` precisa persistir um catálogo offline de sessões, execuções de análise e referências a artefatos científicos, garantindo idempotência, detecção explícita de conflitos, integridade criptográfica e recuperação após falhas sem introduzir frameworks pesados (Spring Boot, Hibernate/JPA) nem armazenar vetores espectrais/I/Q no banco relacional.

## Decisão

1. **SQLite JDBC puro (`org.xerial:sqlite-jdbc:3.47.1.0`):**
   - Acesso exclusivamente via JDBC com `PreparedStatement` e `try-with-resources`.
   - Toda conexão ativa e verifica `PRAGMA foreign_keys = ON`, `PRAGMA journal_mode = WAL` e `PRAGMA busy_timeout = 5000`.
2. **Migrações SQL versionadas (`SqliteSchemaMigrator` + `db/migration/V001__initial_catalog_schema.sql`):**
   - Tabela `schema_migrations(version, description, checksum_sha256, applied_at_utc)` com execução transacional, reexecução idempotente e verificação de checksum SHA-256 contra alteração retroativa.
3. **Modelo relacional:**
   - `observation_session` (`session_id` PK) — pode possuir múltiplas análises; separa `acquisition_start_utc` (nulo quando desconhecido) de `first_imported_at_utc` / `last_updated_at_utc`.
   - `analysis_run` (`analysis_id` PK, FK `session_id`, `package_relpath` UNIQUE) — preserva `analysis_id` do produtor em `analysis/1` (`identity_origin = 'PRODUCER'`). Para o contrato legado `spectrum/v1` (sem `analysis_id`), adota identidade local determinística `legacy-v1-<16 primeiros hex do SHA-256 dos bytes originais>` com `identity_origin = 'LOCAL_CONTENT_HASH'` e `producer_analysis_id = NULL`, sem fabricar identificador de origem.
   - `artifact_reference` (`artifact_id` PK, FKs `analysis_id` e `session_id`, UNIQUE `(analysis_id, relative_path)`) — registra papel, caminho relativo, `sha256`, `byte_count` e `media_type`.
4. **Política de deduplicação e conflito:**
   - `analysis/1`: mesmo `analysis_id` + mesmos hashes -> idempotente (`DUPLICATE_IGNORED`); mesmo `analysis_id` + hash divergente -> `CatalogConflictException` (nunca sobrescreve).
   - `spectrum/v1`: reimportação dos mesmos bytes gera o mesmo `analysis_id` local (`DUPLICATE_IGNORED`); arquivos diferentes da mesma `session_id` geram entradas distintas sob a mesma sessão.
   - Importações concorrentes são arbitradas pelas constraints `PRIMARY KEY`/`UNIQUE` do SQLite com re-consulta do registro vencedor.
5. **Atomicidade SQLite vs. Publicação de Arquivos vs. Recuperação de Falhas:**
   - **Atomicidade do SQLite** cobre exclusivamente as linhas em `observation_session`, `analysis_run` e `artifact_reference`.
   - **Publicação de arquivos** ocorre via staging em `<storageRoot>/artifacts/.staging/<tx_id>/` (com marcador explícito `.observatory-staging-owner`) seguido de `Files.move(..., ATOMIC_MOVE)` dentro da janela da transação SQLite (após inserir `import_state = 'STAGING'` e antes de marcar `COMMITTED` + `COMMIT`).
   - **Recuperação de falhas:** se o commit SQLite falhar após o move, o rollback reverte o banco e remove apenas o diretório recém-movido pela transação atual. Na reinicialização (`reconcileOnStartup()`), registros órfãos em `STAGING` são removidos e somente subdiretórios em `.staging/` que contenham `.observatory-staging-owner` são limpos; entradas sem propriedade confirmada nunca são removidas automaticamente.
   - **Arquivos ausentes ou adulterados:** detectados via verificação `byte_count` + `SHA-256` ao reabrir do catálogo (`CatalogIntegrityException`), sem apagar silenciosamente registros do banco.
6. **Localização configurável e Procedimento de Backup Consistente:**
   - Diretório padrão: `~/.local/share/impossibles-observatory` (sobrescrevível por `-Dobservatory.home=<dir>`, `OBSERVATORY_HOME` ou `--storage=<dir>`), contendo `catalog.db` e `artifacts/`.
   - **Backup consistente:** encerrar a aplicação (ou pausar importações), garantir checkpoint WAL do SQLite (`sqlite3 catalog.db "PRAGMA wal_checkpoint(TRUNCATE);"` ou cópia via `.backup`) e arquivar **conjuntamente** `catalog.db` e a pasta `artifacts/packages/` no mesmo snapshot para preservar a correspondência exata entre referências SQL e arquivos físicos.

## Consequências

- **Positivas:** persistência local determinística, rastreável, segura contra corrupção e pronta para evoluir para histórico (`IO-003`) e anotações locais sem retrabalho estrutural.
- **Trade-offs:** exige backup conjunto do banco e do diretório de artefatos; operações de staging/move assumem que `.staging/` e `packages/` residem no mesmo filesystem (garantido sob o mesmo `artifactsRoot`).
