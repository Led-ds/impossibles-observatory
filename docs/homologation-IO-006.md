# Relatório Formal de Homologação Integrada — IO-006 (Ecossistema Hydra21)

- **Data:** 2026-12-23
- **Escopo:** Homologação integrada ponta a ponta (sem hardware SDR físico) da cadeia completa **Herculoids-Capture (C++) → SpaceGhost-Spectrum (Python) → Impossibles-Observatory (JavaFX/SQLite)**.
- **Branch / Base do Impossibles-Observatory:** `feature/IO-005-006-orchestration-integration` (commit IO-005 `a75ccc2`)

---

## 1. Versões e Commits dos Módulos Integrados

| Módulo | Tecnologia / Versão | Branch / Commit | Executável Utilizado |
|---|---|---|---|
| **Herculoids-Capture** | C++ (`HC-003 / capture/1`) | `main` (sem commit inicial no repo irmão) | `herculoids-capture/build/debug/herculoids-capture` |
| **SpaceGhost-Spectrum** | Python `3.10.12`, `spaceghost-spectrum 0.1.0` | `main` @ `8dbc1d2` (SG-004.2) | `spaceGhost-spectrum/.venv/bin/python -m spaceghost_spectrum.cli` |
| **Impossibles-Observatory** | Java `21.0.12` LTS, JavaFX `21.0.5`, SQLite JDBC `3.47.1.0` | `feature/IO-005-006-orchestration-integration` @ `a75ccc2` | `mvn javafx:run` / `jpackage 21.0.12` (`app-image` Linux) |

---

## 2. Separação entre Homologação Operacional, Contratual e Validação Científica

1. **Homologação Operacional (APROVADA):** orquestração sem shell (`ProcessBuilder`), drenagem assíncrona sem deadlock, timeout, cancelamento cooperativo (`SIGTERM`), bloqueio de concorrência (1 job por vez), persistência de jobs (`V003` `process_job`), reconciliação conservadora na inicialização (PID + `startInstant`), backup consistente (`PRAGMA wal_checkpoint(TRUNCATE)` + cópia conjunta de `catalog.db` e `artifacts/packages/`) e empacotamento local `jpackage --type app-image` para Linux.
2. **Homologação Contratual (APROVADA com nota de governança):** interoperabilidade verificada ponta a ponta sobre `capture/1` (C++ → Python) e `analysis/1` + `spectrum/v1` (Python → Java) com verificação criptográfica `SHA-256` e `byte_count` sobre bytes originais. Nota: o contrato compartilhado `analysis/1` permanece como *proposto* até ratificação formal conjunta (sem ratificação unilateral).
3. **Validação Científica (ESCOPO SINTÉTICO):** todos os ensaios foram conduzidos com fixtures I/Q CU8 sintéticas controladas (sem hardware SDR e sem atribuição astronômica). Candidatos detectados representam exclusivamente sinais sintéticos acima do limiar experimental `robust_baseline_cluster/v1` e **nunca** confirmação física de hidrogênio neutro (HI 21 cm).

---

## 3. Cadeia Real C++ → Python → Java — Identificadores e Hashes

Comandos orquestrados reais executados via `JobCoordinator`:
- Replay C++: `herculoids-capture replay --input <file.cu8> --output <sessions_dir> --sample-rate 16000.0 --session-id <id> --contract-version capture/1 --json` seguido de `herculoids-capture verify --session <dir> --json`.
- Análise Python: `python -m spaceghost_spectrum.cli analyze-scientific --session-dir <dir> --output-dir <out> --analysis-id <id> --fft-size <256|512>`.

| Cenário | `session_id` | `analysis_id` | Job Status | Estado Op. / Científico | `manifest_sha256` |
|---|---|---|---|---|---|
| Controle positivo sintético (`+2000 Hz`, `fft=256`) | `e2e-sess-pos-001` | `e2e-an-pos-001` | `SUCCEEDED` | `OK` / `CANDIDATE` (`1`) | `e5195aa2ada47c0b69d92873627a99fc9cfa8802cf0a4c02e7d105b80e1fb219` |
| Controle negativo sintético (ruído, `fft=256`) | `e2e-sess-neg-001` | `e2e-an-neg-001` | `SUCCEEDED` | `OK` / `NO_CANDIDATE` (`0`) | `7f9cbbe022b2e089140891a4b6ce1ff774efa07d8971f9e8357af614c9c32103` |
| Sinal degenerado/clipado (`fft=256`) | `e2e-sess-inc-001` | `e2e-an-inc-001` | `SUCCEEDED` | `FAILED` / `INCONCLUSIVE` (`valid=false`) | `a3f04b84a53bf87b4f171327637ea245602f45be83bb98d8ef16bcb043704b47` |
| Reprocessamento da mesma sessão (`fft=512`) | `e2e-sess-pos-001` | `e2e-an-pos-reproc-002` | `SUCCEEDED` | `OK` / `CANDIDATE` (`1`) | `16f389be6ba874617643b3d688dcf81cfdb276b90770aab94a8776c6d439ca4c` |

---

## 4. Resultado dos Cenários de Homologação

- **Controle positivo / negativo / inconclusivo:** todos executados nos módulos reais, importados com SHA-256 verificado e preservando `INCONCLUSIVE` sem classificar como sucesso científico.
- **Reprocessamento da mesma sessão:** duas análises (`e2e-an-pos-001` `fft=256` e `e2e-an-pos-reproc-002` `fft=512`) vinculadas a `e2e-sess-pos-001` sem sobrescrita. *Observação operacional registrada:* a flag `--reprocess-of <prev_id>` do `SpaceGhost-Spectrum` exige que o pacote anterior exista no mesmo `--output-dir`; como cada job do `JobCoordinator` reserva um diretório exclusivo, o uso de `--reprocess-of` com diretório isolado requer pré-montagem ou diretório compartilhado de saída (documentado como limitação para evolução futura).
- **Comparação lado a lado:** `e2e-an-pos-001 × e2e-an-neg-001` (`COMPATIBLE_SCALES`, `canSyncY=true`); `e2e-an-pos-001 × e2e-an-pos-reproc-002` (`COMPATIBLE_SCALES_WITH_DIFFERENCES`, `canSyncY=true`, destacando diferença de `fft_size` 256 vs. 512).
- **Pacote corrompido / incompleto / incompatível / cancelamento / timeout / interrupção / nova tentativa / operação offline:** validados nos 70 testes automatizados (`xvfb-run -a mvn -o clean test`) e na bateria E2E.
- **Backup e restauração:** `PRAGMA wal_checkpoint(TRUNCATE)` + cópia conjunta de `catalog.db` e `artifacts/packages/` restaurados em diretório isolado -> **4/4 análises verificadas com SHA-256 íntegro e 5/5 jobs preservados**.
- **Empacotamento local Linux (`jpackage 21.0.12`):** imagem `app-image` (`ImpossiblesObservatory`, `0.6.0`) gerada com sucesso em Linux `x86_64` (sem declaração de portabilidade macOS/Windows).

---

## 5. Parecer Final sobre Prontidão Operacional do MVP de Software

**APROVADO PARA OPERAÇÃO OFFLINE DO MVP DE SOFTWARE (SEM HARDWARE SDR).**

A cadeia completa C++ → Python → Java opera de ponta a ponta com integridade verificada, rastreabilidade, recuperação de falhas, histórico, comparação condicionada e empacotamento local Linux validado.
