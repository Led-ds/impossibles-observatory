# ADR-0008: Orquestração Local de Módulos Externos e Persistência de Jobs (`process_job` — IO-005)

- **Status:** Aceito
- **Data:** 2026-12-23
- **Incremento:** IO-005

## Contexto

O `Impossibles-Observatory` precisa coordenar localmente os módulos `Herculoids-Capture` (C++) e `SpaceGhost-Spectrum` (Python) sem acoplamento de código, sem execução via shell, sem recálculo científico no Java e com rastreabilidade operacional completa e recuperação segura após reinício.

## Decisão

1. **Configuração desacoplada da máquina (`PropertiesModuleConfigStore`):**
   - Armazena caminhos dos executáveis, diretório de trabalho e timeout em `<storageRoot>/modules.properties`, sem caminhos absolutos fixos no código-fonte.
   - `JobCoordinator.checkModules(...)` verifica existência, permissão executável e consulta `--help` (Herculoids-Capture) e `importlib.metadata` (SpaceGhost-Spectrum) para classificar cada módulo como `AVAILABLE`, `UNAVAILABLE` ou `INCOMPATIBLE`.
2. **Execução segura sem shell (`LocalProcessAdapter`):**
   - Usa `ProcessBuilder(List<String>)` com argumentos separados conforme as CLIs reais (`replay`/`verify` e `-m spaceghost_spectrum.cli analyze-scientific`).
   - Drena `stdout` e `stderr` em threads daemon independentes para eliminar risco de deadlock em saídas volumosas, gravando log com limite de bytes e aviso explícito de truncamento.
   - Concorrência limitada inicialmente a 1 job orquestrado por vez (`AtomicBoolean`) com diretório exclusivo por job (`workDir`).
   - Cancelamento cooperativo envia `SIGTERM` (`Process.destroy()`) com escalonamento para `destroyForcibly()` após grace period de 3s.
3. **Migração `V003__create_process_job.sql` e separação de estados:**
   - Estados do job (`PENDING`, `RUNNING`, `SUCCEEDED`, `FAILED`, `CANCELLED`, `TIMED_OUT`, `INTERRUPTED`) são mantidos estritamente separados de `operational_status` e `scientific_outcome` dos produtores.
   - Código de saída `0` **nunca** é considerado suficiente: `Herculoids-Capture` exige `verify --session` com sucesso; `SpaceGhost-Spectrum` exige publicação válida e importação verificada por SHA-256 em `CatalogService`.
   - Um pacote `analysis/1` finalizado com resultado científico `INCONCLUSIVE` resulta em job `SUCCEEDED` preservando `scientific_outcome = INCONCLUSIVE` no catálogo.
4. **Reconciliação conservadora na inicialização:**
   - Verifica `process_pid` **e** `process_start_instant` via `ProcessHandle.of(pid)` (nunca confia apenas na existência do PID); não encerra processos desconhecidos e não reinicia automaticamente jobs interrompidos, marcando-os como `INTERRUPTED`.

## Consequências

- **Positivas:** cadeia operacional completa C++ → Python → Java controlada, auditável e segura offline, mantendo a interface JavaFX 100% responsiva via `jobExecutor` dedicado.
- **Trade-offs:** execução sequencial (1 job por vez) intencional para simplicidade e previsibilidade de disco/CPU no MVP desktop.
