# Arquitetura — Impossibles-Observatory (IO-001)

## 1. Registro de Pré-Implementação

Na verificação inicial do diretório `~/Documentos/workspace/Hydra21/impossibles-observatory`:
- O diretório encontrava-se vazio, sem repositório Git inicializado.
- **Ausência registrada:** o *Documento Mestre / Caderno Técnico v0.1.0* não estava presente localmente neste diretório. As decisões estruturais do incremento `IO-001` foram portanto alinhadas diretamente aos requisitos especificados e formalizadas nos ADRs em `docs/adr/`.

## 2. Visão em Camadas

O sistema adota separação estrita em quatro camadas, com dependências apontando sempre para dentro (`presentation` / `infrastructure` -> `application` -> `domain`):

```text
+---------------------------------------------------------------+
| presentation (JavaFX, FXML, CSS, MainController, Formatter)   |
+-------------------------------+-------------------------------+
                                |
                                v
+---------------------------------------------------------------+
| application (LoadSpectrumUseCase, SpectrumRepository [porta]) |
+-------------------------------+-------------------------------+
                                |
                                v
+---------------------------------------------------------------+
| domain (Spectrum, SourceKind, SpectrumValidator, Exceptions)  |
+-------------------------------^-------------------------------+
                                |
+-------------------------------+-------------------------------+
| infrastructure (JsonSpectrumRepository, SpectrumDto, Jackson) |
+---------------------------------------------------------------+
```

### Responsabilidades

- **`domain`**:
  - `Spectrum`: `record` imutável que garante as invariantes do contrato `spectrum/v1` na construção e expõe somente consultas de leitura (`pointCount`, `hasCandidate`, `minPowerDb`, `maxPowerDb`, `minOffsetHz`, `maxOffsetHz`).
  - `SourceKind`: enum alinhado ao `SpaceGhost-Spectrum` que distingue `SYNTHETIC` (`"synthetic"` -> `"Sintético"`) de `FILE_IQ` (`"file_iq"` -> `"Arquivo I/Q processado"`, sem presumir origem astronômica real). Origens desconhecidas (incluindo `"observed"`) são rejeitadas explicitamente sem aliases silenciosos.
  - `SpectrumValidator`: valida versão, campos obrigatórios, dimensões idênticas entre `offset_hz`, `power_db_relative` e `fft_size`, ordenação estritamente crescente de `offset_hz`, finitude de todos os números e positividade de `sample_rate_hz`, `fft_size` e `center_frequency_hz` (quando presente — mantida como `> 0` porque frequências centrais de RF físicas são estritamente positivas, devendo banda base relativa informar `null`).
- **`application`**:
  - `SpectrumRepository`: porta de leitura que isola o caso de uso do formato/biblioteca de serialização.
  - `LoadSpectrumUseCase`: valida pré-condições de arquivo local (existência, arquivo regular, legibilidade) e delega ao repositório. Preparado para receber regras futuras de catálogo sem acoplar à UI.
- **`infrastructure`**:
  - `SpectrumDto` e `JsonSpectrumRepository`: leitura local via Jackson (`ACCEPT_FLOAT_AS_INT = false`) e tradução de falhas de sintaxe/I/O em `SpectrumException` com mensagens claras.
- **`presentation`**:
  - `ObservatoryApp` + `main-view.fxml` + `observatory.css`: estrutura visual declarativa e estilização separadas do código Java.
  - `MainController`: orquestra seleção de arquivo, executa `LoadSpectrumUseCase` em `javafx.concurrent.Task` (fora da UI thread), atualiza gráfico e metadados na JavaFX Application Thread e limpa integralmente a tela em caso de erro.
  - `SpectrumFormatter`: formatação pura e testável de grandezas físicas sem acoplamento ao toolkit JavaFX.

## 3. Integridade Científica

- Nenhuma rotina recalcula FFT, normaliza potência ou altera qualquer valor vindo do arquivo JSON.
- O eixo X exibe exclusivamente `Frequência relativa (Hz)` (`offset_hz`), mantendo `center_frequency_hz` separada no painel de parâmetros quando conhecida.
- Quando `candidate_offset_hz` está presente, a UI traça uma referência visual vertical na frequência relativa informada e rotula a marcação como preliminar, sem qualquer afirmação de confirmação de hidrogênio.
