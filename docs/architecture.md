# Arquitetura — Impossibles-Observatory

## 1. Registro de Documentação de Referência e Convenções

- **Caderno Técnico (`RA21-CT-003`, v0.1.0):** presente localmente em [Impossibles-Observatory_Caderno_Tecnico_v0.1.0.md](Impossibles-Observatory_Caderno_Tecnico_v0.1.0.md) (adicionado após a entrega inicial `IO-001` e preservado sem alterações retroativas).
- **Documento Mestre (`RA21-DM-001`, v0.1.0):** permanece indisponível localmente neste diretório.
- **Pacote Java adotado (`com.hydra21.observatory`):** preservado conforme consolidado em `IO-001` a `IO-001.C`. A divergência frente ao nome provisório `br.com.alexsoares.impossibles` sugerido no Caderno Técnico está formalizada no [ADR-0005](adr/ADR-0005-suporte-contrato-analysis-v1-e-pacote-java.md).

## 2. Visão em Camadas

O sistema adota separação estrita em quatro camadas, com dependências apontando sempre para dentro (`presentation` / `infrastructure` -> `application` -> `domain`):

```text
+-------------------------------------------------------------------------+
| presentation (JavaFX, FXML, CSS, MainController, SpectrumFormatter)     |
+------------------------------------+------------------------------------+
                                     |
                                     v
+-------------------------------------------------------------------------+
| application (LoadSpectrumUseCase, LoadAnalysisPackageUseCase,           |
|              SpectrumRepository, AnalysisPackageRepository,             |
|              LoadedDataset)                                             |
+------------------------------------+------------------------------------+
                                     |
                                     v
+-------------------------------------------------------------------------+
| domain (Spectrum, SourceKind, SpectrumValidator, AnalysisPackage,       |
|         AnalysisPackageValidator, OperationalStatus, ScientificOutcome, |
|         FrequencyAxisKind, SpectrumException)                           |
+------------------------------------^------------------------------------+
                                     |
+------------------------------------+------------------------------------+
| infrastructure (JsonSpectrumRepository, SpectrumDto,                    |
|                 AnalysisPackageReader, SpectrumCsvParser, DTOs Jackson) |
+-------------------------------------------------------------------------+
```

### Responsabilidades por Camada

- **`domain`** (zero dependências de JavaFX ou Jackson):
  - **Contrato `spectrum/v1`:** `Spectrum`, `SourceKind` (`SYNTHETIC` -> `"Sintético"`, `FILE_IQ` -> `"Arquivo I/Q processado"`), `SpectrumValidator` (`offset_hz.size() == power_db_relative.size() == fft_size`, `center_frequency_hz > 0` quando presente).
  - **Contrato `analysis/1`:** `AnalysisPackage` e registros imutáveis de proveniência, parâmetros, referências, qualidade, candidatos, integridade de artefatos e pontos espectrais com máscara `is_valid`; `AnalysisPackageValidator` garante consistência cruzada entre manifesto, qualidade, candidatos e `spectrum.csv`.
- **`application`** (zero dependências de JavaFX ou Jackson):
  - Portas `SpectrumRepository`, `AnalysisPackageRepository`, `CatalogRepository` e `ArtifactStore`.
  - Casos de uso `LoadSpectrumUseCase` (`spectrum/v1`), `LoadAnalysisPackageUseCase` (`analysis/1`), `CatalogService` (importação idempotente, conflitos, recuperação), `ObservationHistoryService` (histórico filtrado/paginado e integridade por artefato) e `SpectrumComparisonService` (comparação documental lado a lado A × B, ver [ADR-0007](adr/ADR-0007-historico-paginado-e-comparacao-lado-a-lado.md)).
- **`infrastructure`**:
  - `JsonSpectrumRepository`: leitura local de `spectrum/v1` via Jackson (`ACCEPT_FLOAT_AS_INT = false`) com suporte a `loadWithRawBytes`.
  - `AnalysisPackageReader` e `SpectrumCsvParser`: leitura segura de pacotes `analysis/1` com proteção contra *path traversal* e symlinks, rejeição de `.ops`/arquivos parciais, limites explícitos de leitura, cálculo de `SHA-256` e `byte_count` sobre os bytes originais em memória e parsing a partir do mesmo buffer validado.
  - `SqliteConnectionFactory`, `SqliteSchemaMigrator`, `SqliteCatalogRepository`, `LocalArtifactStore` e `ObservatoryStorageConfig`: catálogo persistente em SQLite (`PRAGMA foreign_keys = ON`, WAL, migração `V001`), armazenamento seguro de artefatos com staging e recuperação na inicialização (ver [ADR-0006](adr/ADR-0006-catalogo-persistente-sqlite-e-recuperacao.md)).
- **`presentation`**:
  - `ObservatoryApp` + `main-view.fxml` + `observatory.css`: estrutura declarativa e estilização separadas do controlador.
  - `MainController`: disponibiliza ações explícitas **"Abrir espectro"** (`spectrum/v1`) e **"Abrir análise (analysis/1)"**, executa leitura/validação em `javafx.concurrent.Task` fora da JavaFX Application Thread com controle monotônico `activeRequestId` e cancelamento de tarefa obsoleta, limpa integralmente a tela em caso de erro e plota apenas segmentos válidos (`is_valid == true`) em `analysis/1`.
  - `SpectrumFormatter`: formatação pura e testável das grandezas científicas e unidades explícitas.

## 3. Integridade Científica

- Nenhuma rotina recalcula FFT, PSD, linha de base ou detecção de candidatos, nem converte silenciosamente `normalized_iq_power_per_hz` (PSD linear) para `dB` ou vice-versa.
- Eixos distinguem explicitamente frequência relativa (`offset_hz` / `relative_baseband_hz`) de frequência observada (`absolute_observed_hz`).
- Candidatos são sempre apresentados como marcações preliminares, sem afirmação de confirmação física de hidrogênio neutro (HI 21 cm).
