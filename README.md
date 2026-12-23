# Impossibles-Observatory

Instrumento científico desktop offline do ecossistema **Hydra21** para abertura, validação de integridade e inspeção visual de espectros locais produzidos pelo **SpaceGhost-Spectrum**.

> **Entregas concluídas (MVP de Software Completo):** `IO-001` (visualizador desktop), `IO-001.V` (homologação inicial), `IO-001.C` (harmonização `spectrum/v1`), `IO-002.A` (Git local + contrato `analysis/1`), `IO-002.B` (catálogo SQLite + hardening `V002`), `IO-003` (histórico filtrado/paginado), `IO-004` (comparação lado a lado A × B), `IO-005` (orquestração local C++/Python + `V003`) e `IO-006` (homologação integrada E2E + validação `jpackage` Linux).

## Stack e Versões Verificadas

| Componente | Versão |
|---|---|
| Java (JDK) | `21` (verificado com OpenJDK `21.0.12` LTS Zulu) |
| Apache Maven | `3.6.3` |
| JavaFX (`javafx-controls`, `javafx-fxml`) | `21.0.5` |
| `javafx-maven-plugin` | `0.0.8` |
| Jackson (`jackson-databind`) | `2.18.2` |
| SQLite JDBC (`org.xerial:sqlite-jdbc`) | `3.47.1.0` |
| JUnit 5 (`junit-jupiter`) | `5.11.3` |

## Estrutura do Projeto

```text
impossibles-observatory/
├── CHANGELOG.md
├── AGENTS.md
├── README.md
├── pom.xml
├── docs/
│   ├── Impossibles-Observatory_Caderno_Tecnico_v0.1.0.md
│   ├── architecture.md
│   ├── acceptance-and-backlog.md
│   ├── homologation-IO-001V.md
│   ├── homologation-IO-001C.md
│   ├── homologation-IO-006.md
│   └── adr/
│       ├── ADR-0001-arquitetura-em-camadas-javafx.md
│       ├── ADR-0002-contrato-provisorio-spectrum-v1.md
│       ├── ADR-0003-estrategia-concorrencia-e-falhas-ui.md
│       ├── ADR-0004-harmonizacao-contrato-spectrum-v1.md
│       ├── ADR-0005-suporte-contrato-analysis-v1-e-pacote-java.md
│       ├── ADR-0006-catalogo-persistente-sqlite-e-recuperacao.md
│       ├── ADR-0007-historico-paginado-e-comparacao-lado-a-lado.md
│       └── ADR-0008-orquestracao-processos-locais-e-process-job.md
├── fixtures/
│   ├── synthetic-spectrum-with-candidate.json
│   ├── synthetic-spectrum-no-candidate.json
│   └── file-iq-spectrum-sample.json
├── schemas/
│   └── spectrum-v1.schema.json
└── src/
    ├── main/java/com/hydra21/observatory/{domain,application,infrastructure,presentation}/
    ├── main/resources/
    │   ├── com/hydra21/observatory/presentation/{main-view.fxml,observatory.css}
    │   └── db/migration/{V001__initial_catalog_schema.sql,V002__add_ingestion_modality_and_provenance.sql,V003__create_process_job.sql}
    └── test/java/com/hydra21/observatory/{domain,application,infrastructure,presentation}/
```

## Como Compilar, Testar e Executar

### 1. Compilar e executar testes (headless ou com GUI sob Xvfb)

```bash
# Headless (testes unitários e de integração de domínio/infra/aplicação)
mvn clean test

# Suíte completa incluindo testes reais da interface JavaFX sob Xvfb
xvfb-run -a mvn clean test
```

### 2. Executar a aplicação desktop JavaFX

```bash
mvn javafx:run
```

Opcionalmente, é possível iniciar a aplicação já carregando um espectro `spectrum/v1` ou um pacote `analysis/1`:

```bash
# Abrir espectro legado spectrum/v1
mvn javafx:run -Djavafx.args="--file=fixtures/synthetic-spectrum-with-candidate.json"

# Abrir pacote científico analysis/1 (diretório contendo analysis-manifest.json)
mvn javafx:run -Djavafx.args="--analysis=/caminho/para/pacote-analysis-v1"
```

### 3. Gerar pacote Maven e imagem local Linux (`jpackage`)

```bash
# Empacotar JAR da versão 0.6.0
mvn clean package -DskipTests

# Preparar dependências e gerar app-image Linux com jpackage (JDK 21+)
mkdir -p build-jpackage/input
mvn dependency:copy-dependencies -DoutputDirectory=build-jpackage/input
cp target/impossibles-observatory-0.6.0.jar build-jpackage/input/
jpackage --type app-image \
  --name ImpossiblesObservatory \
  --app-version 0.6.0 \
  --input build-jpackage/input \
  --main-jar impossibles-observatory-0.6.0.jar \
  --main-class com.hydra21.observatory.presentation.Launcher \
  --dest build-jpackage/out
```

## Contratos Suportados

1. **`spectrum/v1` (legado):** JSON único validado contra [schemas/spectrum-v1.schema.json](schemas/spectrum-v1.schema.json) (`source_kind`: `synthetic` ou `file_iq`, `offset_hz` em Hz relativos, `power_db_relative` em dB relativos à mediana, `len == fft_size`).
2. **`analysis/1` (pacote científico proposto — SG-004.1/SG-004.2):** diretório contendo `analysis-manifest.json`, `spectrum.csv` (PSD linear em `normalized_iq_power_per_hz` com máscara `is_valid`), `quality.json` e `candidates.json`, com verificação de `SHA-256` e `byte_count` sobre os bytes originais e proteção contra *path traversal* e symlinks.

## Armazenamento Local e Backup Consistente

- **Localização padrão:** `~/.local/share/impossibles-observatory` (configurável por `-Dobservatory.home=<dir>`, variável `OBSERVATORY_HOME` ou `--storage=<dir>`):
  - `catalog.db`: catálogo relacional SQLite (metadados, sessões, análises, hashes e referências; sem vetores espectrais ou I/Q brutos).
  - `artifacts/packages/`: cópias imutáveis dos bytes originais validados dos pacotes `analysis/1` e arquivos `spectrum/v1`.
  - `artifacts/.staging/`: área temporária de importação reconciliada automaticamente na inicialização.
- **Backup consistente:** feche a aplicação (ou aguarde término de importações), faça checkpoint do WAL (`sqlite3 catalog.db "PRAGMA wal_checkpoint(TRUNCATE);"`) e arquive **juntos** `catalog.db` e `artifacts/packages/` no mesmo snapshot.

## Versões dos Módulos Irmãos Utilizadas na Homologação Integrada (IO-006)

- **Herculoids-Capture (C++):** `HC-003 / capture/1` (`main`, replay + `verify`).
- **SpaceGhost-Spectrum (Python):** `0.1.0` em Python `3.10.12` (`main` @ `8dbc1d2`, SG-004.2, `analyze-scientific`).
- Relatório detalhado com comandos, IDs de sessão/análise e hashes `SHA-256` em [docs/homologation-IO-006.md](docs/homologation-IO-006.md).

## Documentação de Referência e Limitações Atuais

- O Caderno Técnico (`RA21-CT-003`, v0.1.0) está disponível em [docs/Impossibles-Observatory_Caderno_Tecnico_v0.1.0.md](docs/Impossibles-Observatory_Caderno_Tecnico_v0.1.0.md); o Documento Mestre (`RA21-DM-001`) permanece ausente localmente neste diretório.
- Operação 100% offline, sem Spring Boot, API web, nuvem, hardware SDR físico ou recálculo científico no Java.
- A homologação integrada foi conduzida exclusivamente com sinais I/Q sintéticos em Linux `x86_64` e **não** representa confirmação física de hidrogênio neutro (HI 21 cm) nem valida portabilidade para macOS/Windows.
- Comparação visual restrita ao modo lado a lado (sem sobreposição no mesmo gráfico); contrato `analysis/1` permanece como proposto até ratificação formal conjunta; uso da flag `--reprocess-of` exige que a análise anterior resida no mesmo `--output-dir`.
