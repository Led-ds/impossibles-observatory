# Relatório de Homologação e Interoperabilidade — IO-001.V

- **Projeto:** `Impossibles-Observatory` (Hydra21)
- **Data:** 2026-12-22
- **Escopo:** Homologação da entrega `IO-001` e validação de interoperabilidade somente leitura com artefatos reais produzidos pelo `SpaceGhost-Spectrum` (`spectrum/v1`).

---

## 1. Artefatos Consultados do SpaceGhost-Spectrum (Somente Leitura)

Foram inspecionados em modo estritamente somente leitura, sem qualquer modificação:
- Schema JSON: `../spaceGhost-spectrum/schemas/spectrum.v1.schema.json`
- Especificação: `../spaceGhost-spectrum/docs/spectrum_v1_contract.md`
- Saídas reais `spectrum.json` produzidas pelo Python:
  1. `../spaceGhost-spectrum/outputs/sg001/tone_pos_2000hz/spectrum.json` (`source_kind: "synthetic"`, `candidate_offset_hz: 2000.0`, `fft_size: 256`)
  2. `../spaceGhost-spectrum/outputs/sg001/tone_neg_2000hz/spectrum.json` (`source_kind: "synthetic"`, `candidate_offset_hz: -2000.0`, `fft_size: 256`)
  3. `../spaceGhost-spectrum/outputs/sg001/noise_only/spectrum.json` (`source_kind: "synthetic"`, `candidate_offset_hz: null`, `fft_size: 256`)
  4. `../spaceGhost-spectrum/outputs/sg002_demo/spectrum.json` (`source_kind: "file_iq"`, `candidate_offset_hz: -2000.0`, `fft_size: 256`)

---

## 2. Comparação de Contratos (`spectrum/v1`)

| Campo | SpaceGhost-Spectrum (Python) | Impossibles-Observatory (Java) | Status |
|---|---|---|---|
| `schema_version` | `const: "spectrum/v1"` | Exato `"spectrum/v1"` | **Compatível** |
| `session_id` | `string` (`minLength: 1`) | `String` não vazia/branco | **Compatível** |
| `source_kind` | `enum: ["synthetic", "file_iq"]` | `enum: ["synthetic", "observed"]` | **DIVERGÊNCIA (Incompatível para SG-002)** |
| `sample_rate_hz` | `number > 0` (Hz, finito) | `double > 0` (Hz, finito) | **Compatível** |
| `fft_size` | `integer >= 1` (bins) | `int > 0` (rejeita float via Jackson `ACCEPT_FLOAT_AS_INT=false`) | **Compatível** |
| `offset_hz` | `number[]`, estritamente crescente, Hz relativos ao centro, `len == fft_size` | `List<Double>`, estritamente crescente, Hz relativos, `size >= 1` e igual a `power_db_relative` | **Compatível na leitura** *(Java é menos restritivo quanto a `len == fft_size`)* |
| `power_db_relative` | `number[]`, dB relativos à mediana linear (não dBm), `len == fft_size` | `List<Double>`, dB relativos (sem recálculo/normalização), mesma dimensão de `offset_hz` | **Compatível** |
| `candidate_offset_hz` | `number \| null` (Hz relativos, finito) | `Optional<Double>` (Hz relativos, finito ou `null`) | **Compatível** |
| `center_frequency_hz` | `number \| null` (Hz RF, finito) | `Optional<Double>` (`> 0` finito ou `null`) | **Compatível** *(Java exige `> 0` quando não nulo; sem conflito para RF real ou `null`)* |
| Propriedades extras | `additionalProperties: false` | Schema com `additionalProperties: false`; parser Jackson tolerante (`FAIL_ON_UNKNOWN_PROPERTIES=false`) | **Compatível** |

### Detalhamento da Divergência Crítica em `source_kind`

- **Origem da divergência:** o `SpaceGhost-Spectrum` exporta `"synthetic"` nos experimentos SG-001 e `"file_iq"` nas sessões SigMF CU8 importadas do `Herculoids-Capture` (SG-002). Já o `Impossibles-Observatory` (IO-001) definiu `SourceKind` com `"synthetic"` e `"observed"`.
- **Impacto observado na interface real:**
  - Arquivos SG-001 (`source_kind: "synthetic"`): importam e renderizam corretamente sem perda ou alteração de valores científicos.
  - Arquivo SG-002 (`outputs/sg002_demo/spectrum.json`, `source_kind: "file_iq"`): é rejeitado de forma limpa e segura pela validação (`Valor inválido para 'source_kind': 'file_iq'. Esperado 'synthetic' ou 'observed'.`), limpando a tela e exibindo o banner de erro.
- **Ação nesta etapa:** nenhuma mudança de contrato foi aplicada unilateralmente, pois alterações de vocabulário de contrato exigem revisão e alinhamento formal entre Python e Java (recomendação: definir se `spectrum/v1` adota `enum: ["synthetic", "file_iq", "observed"]` ou padroniza o termo para sessões importadas de arquivo I/Q vs. observadas).

---

## 3. Correção Pontual Realizada no Impossibles-Observatory

Durante a verificação do requisito de **troca rápida de arquivos** (`MainController`):
- Adicionado controle de sequência monotônica (`activeRequestId`) e cancelamento da `Task` em andamento (`activeTask.cancel(true)`) em `MainController.loadSpectrumAsync(Path)`. Isso garante que callbacks atrasados de carregamentos anteriores (sucesso, falha ou cancelamento) sejam descartados caso o operador inicie rapidamente outra abertura, impedindo que qualquer resultado anterior sobrescreva o estado atual.
- Extraída a abstração package-private `filePrompt` (mantendo o `FileChooser` nativo do JavaFX como padrão em produção) para permitir teste automatizado real do clique no botão **"Abrir espectro"** em `MainControllerUiTest`.

---

## 4. Resultados dos Testes e Evidências

### Testes Automatizados (`xvfb-run -a mvn -o clean test`)
- `SpectrumValidatorTest`: **8/8** aprovados
- `JsonSpectrumRepositoryTest`: **7/7** aprovados
- `LoadSpectrumUseCaseTest`: **4/4** aprovados
- `SpectrumFormatterTest`: **5/5** aprovados
- `MainControllerUiTest` (GUI JavaFX real sob Xvfb): **3/3** aprovados
  - Abertura pelo botão **"Abrir espectro"** com candidato e sem candidato;
  - Abertura de arquivo inválido após válido com limpeza integral de gráfico, metadados e badge;
  - Troca rápida de arquivos (incluindo carregamento lento seguido de rápido e troca rápida terminando em inválido) sem vazamento de resultado anterior.
- **Total:** **27 testes executados, 0 falhas, 0 erros, 0 ignorados.**

### Validação Visual na Interface JavaFX com Arquivos Reais do Python
1. **`sg001/tone_pos_2000hz/spectrum.json`:** renderizou os 256 bins (`-8.000 Hz` a `+7.937,5 Hz`), taxa `16.000 Hz`, badge `SINTÉTICO · DADO SIMULADO`, frequência central `Não informada` e marcador vertical tracejado exatamente sobre o pico em `+2.000 Hz (relativo)` com aviso *"Marcação preliminar — sem confirmação física."*.
2. **`sg001/noise_only/spectrum.json`:** renderizou os 256 bins de ruído em torno de `0 dB`, exibindo `Sem candidato`, `Não informada` e sem marcador de candidato.
3. **`sg002_demo/spectrum.json` (`source_kind: "file_iq"`):** rejeitado com mensagem clara no banner de erro, mantendo a tela e os metadados limpos (`Nenhum espectro carregado`).

---

## 5. Parecer Final de Homologação (IO-001.V)

**APROVADO COM RESSALVA DE CONTRATO (`source_kind`) ANTES DO INCREMENTO DE PERSISTÊNCIA.**

- A entrega **IO-001** atende integralmente aos critérios técnicos, científicos, de concorrência e de interface desktop offline, interoperando com 100% de fidelidade com os espectros sintéticos (`SG-001`) produzidos pelo `SpaceGhost-Spectrum`.
- **Pendência bloqueante para interoperabilidade com SG-002 (e recomendada para fechamento antes da persistência SQLite):** alinhar formalmente o domínio de valores de `source_kind` entre `SpaceGhost-Spectrum` (`synthetic`, `file_iq`) e `Impossibles-Observatory` (`synthetic`, `observed`).
