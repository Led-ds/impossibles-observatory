# Relatório de Consolidação e Interoperabilidade — IO-001.C

- **Projeto:** `Impossibles-Observatory` (Hydra21)
- **Data:** 2026-12-22
- **Escopo:** Harmonização definitiva do contrato provisório `spectrum/v1` com o `SpaceGhost-Spectrum` (SG-001 e SG-002), documentação de código em português do Brasil e validação de aceite antes da persistência SQLite.

---

## 1. Matriz Final de Compatibilidade (`spectrum/v1`)

| Campo | SpaceGhost-Spectrum (Python) | Impossibles-Observatory (Java) | Status |
|---|---|---|---|
| `schema_version` | `const: "spectrum/v1"` | Exato `"spectrum/v1"` | **100% Compatível** |
| `session_id` | `string` (`minLength: 1`) | `String` não vazia/branco | **100% Compatível** |
| `source_kind` | `enum: ["synthetic", "file_iq"]` | `enum: ["synthetic", "file_iq"]` (`"Sintético"` / `"Arquivo I/Q processado"`) | **100% Compatível** *(sem alias para `observed`)* |
| `sample_rate_hz` | `number > 0` (Hz, finito) | `double > 0` (Hz, finito) | **100% Compatível** |
| `fft_size` | `integer >= 1` (bins) | `int > 0` (rejeita float via Jackson `ACCEPT_FLOAT_AS_INT=false`) | **100% Compatível** |
| `offset_hz` | `number[]`, crescente, Hz relativos, `len == fft_size` | `List<Double>`, estritamente crescente, Hz relativos, `size == fft_size` | **100% Compatível** |
| `power_db_relative` | `number[]`, dB relativos à mediana linear, `len == fft_size` | `List<Double>`, dB relativos à mediana, `size == fft_size` (sem recálculo) | **100% Compatível** |
| `candidate_offset_hz` | `number \| null` (Hz relativos, finito) | `Optional<Double>` (Hz relativos, finito ou `null`) | **100% Compatível** |
| `center_frequency_hz` | `number \| null` (Hz RF, finito) | `Optional<Double>` (`> 0` finito ou `null`) | **Compatível (restrição documentada)** |

### Análise da Restrição de `center_frequency_hz`

- O produtor `SpaceGhost-Spectrum` declara `number | null` (finito), enviando `null` em experimentos em banda base relativa e frequência em Hz quando conhecida.
- O `Impossibles-Observatory` mantém intencionalmente a validação `> 0` quando o campo não é nulo, pois uma frequência central de RF física conhecida é estritamente positiva; valores `<= 0` não representam sintonia RF válida e devem ser expressos como `null`.

---

## 2. Resultados dos Testes e Validação Visual (Xvfb)

- **Suíte completa (`xvfb-run -a mvn -o clean test`):** **31/31 testes aprovados** (`0` falhas, `0` erros, `0` ignorados):
  - `SpectrumValidatorTest`: 10/10 (incluindo rejeição de `observed`, `fft_size != pointCount` e `center_frequency_hz <= 0`)
  - `JsonSpectrumRepositoryTest`: 9/9 (incluindo `file_iq`, rejeição de `observed` e rejeição de `fft_size != pointCount`)
  - `SpectrumFormatterTest`: 5/5
  - `LoadSpectrumUseCaseTest`: 4/4
  - `MainControllerUiTest`: 3/3 (botão **"Abrir espectro"** com `synthetic` com/sem candidato e `file_iq`, erro após válido e troca rápida de arquivos)
- **Validação visual real com saídas do Python (`SpaceGhost-Spectrum`):**
  1. `outputs/sg001/tone_pos_2000hz/spectrum.json`: badge `SINTÉTICO · DADO SIMULADO`, 256 bins, candidato em `+2.000 Hz (relativo)` com aviso preliminar.
  2. `outputs/sg001/noise_only/spectrum.json`: badge `SINTÉTICO · DADO SIMULADO`, 256 bins, `Sem candidato`, `Não informada`.
  3. `outputs/sg002_demo/spectrum.json`: badge `ARQUIVO I/Q PROCESSADO`, origem `Arquivo I/Q processado (file_iq)`, 256 bins (`-8.000 Hz` a `+7.937,5 Hz`), candidato em `-2.000 Hz (relativo)` sobre o pico espectral (~17 dB), sem presumir origem astronômica real e sem confirmação de hidrogênio.

---

## 3. Parecer Final de Compatibilidade (IO-001.C)

**HOMOLOGADO COM INTEROPERABILIDADE PLENA ENTRE JAVA E PYTHON (`spectrum/v1`).**

As pendências apontadas em `IO-001.V` foram integralmente encerradas. O `Impossibles-Observatory` está pronto para receber o próximo incremento planejado (`IO-002`, persistência local SQLite) sobre um contrato estável e validado ponta a ponta.
