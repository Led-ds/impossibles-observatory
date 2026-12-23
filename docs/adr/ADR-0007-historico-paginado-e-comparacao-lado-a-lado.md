# ADR-0007: Histórico Paginado de Observações (IO-003) e Comparação Lado a Lado (IO-004)

- **Status:** Aceito
- **Data:** 2026-12-23
- **Incrementos:** IO-002.B (hardening V002), IO-003 e IO-004

## Contexto

Após consolidar o catálogo SQLite (`IO-002.B`), era necessário:
1. Reforçar a recuperação para mortes abruptas entre a publicação em `packages/` e o `COMMIT` SQLite, além de separar explicitamente a modalidade de entrada (`ingestion_modality`) da origem declarada (`scientific_origin`) via migração incremental `V002`.
2. Evoluir a listagem do catálogo em um histórico paginado, filtrável e ordenável com verificação individual de integridade dos artefatos sem exclusão definitiva de evidências (`IO-003`).
3. Oferecer comparação visual lado a lado entre duas análises do catálogo sem sobreposição e sem mascarar incompatibilidades de unidade, escala ou metadados ausentes (`IO-004`).

## Decisão

1. **Recuperação pós-publicação com marcador de transação pendente (`.pending-<txId>.tx`) + PID:**
   - Antes de mover `payload -> packages/`, grava-se `.pending-<txId>.tx` com PID e `target_relpath`, removido após `COMMIT`. Em `reconcileOnStartup()`, transações de PIDs vivos são preservadas, pacotes órfãos de PIDs mortos com `.pending-*.tx` são revertidos com segurança e pacotes não rastreados sem `.pending-*.tx` são apenas relatados sem remoção.
2. **Migração `V002__add_ingestion_modality_and_provenance.sql`:**
   - Acrescenta `ingestion_modality`, `source_session_ref`, `window_name`, `estimator_version`, `detector_version`, `bin_spacing_hz`, `valid_windows`, `frequency_reference` e `doppler_correction` em `analysis_run`, mantendo `V001` inalterada.
3. **Histórico paginado (`ObservationHistoryService`):**
   - Consultas parametrizadas com `LIMIT`/`OFFSET` e `COUNT(*)` no SQLite; verificação individual de integridade por artefato (`OK`, `MISSING`, `TAMPERED`, `UNSAFE_PATH`) sem exclusão definitiva de evidências.
4. **Comparação documental lado a lado (`SpectrumComparisonService`):**
   - Independente da UI JavaFX; compara exclusivamente metadados e artefatos existentes sem normalizar, interpolar ou recalcular FFT/PSD.
   - Bloqueia sincronização de eixo Y sempre que unidades ou contratos divergirem (ex.: `spectrum/v1` dB vs `analysis/1` PSD linear), exibe advertências explícitas para `INCONCLUSIVE`/`FAILED`/`DEGRADED` e gera ressalvas para metadados ausentes (frequência central, apontamento, calibração).
   - Preserva máscaras `is_valid` (lacunas reais) nos dois gráficos lado a lado e usa `activeComparisonRequestId` contra condições de corrida em trocas rápidas.

## Consequências

- **Positivas:** rastreabilidade completa do histórico offline e comparação transparente sem indução de falsa equivalência quantitativa ou confirmação de hidrogênio.
- **Trade-offs:** sobreposição de curvas no mesmo gráfico permanece intencionalmente fora do escopo deste incremento.
