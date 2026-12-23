# Impossibles-Observatory

Instrumento científico desktop offline do ecossistema **Hydra21** para abertura, validação e inspeção visual de espectros locais em formato JSON (`spectrum/v1`).

> **Entregas concluídas:** `IO-001` (aplicação desktop funcional offline), `IO-001.V` (homologação) e `IO-001.C` (harmonização integral do contrato `spectrum/v1` com o SpaceGhost-Spectrum). Sem persistência em banco, sem conexão em tempo real e sem recálculo científico.

## Stack e Versões Verificadas

| Componente | Versão |
|---|---|
| Java (JDK) | `21` (verificado com OpenJDK `21.0.12` LTS Zulu) |
| Apache Maven | `3.6.3` |
| JavaFX (`javafx-controls`, `javafx-fxml`) | `21.0.5` |
| `javafx-maven-plugin` | `0.0.8` |
| Jackson (`jackson-databind`) | `2.18.2` |
| JUnit 5 (`junit-jupiter`) | `5.11.3` |

## Estrutura do Projeto

```text
impossibles-observatory/
├── docs/
│   ├── architecture.md
│   ├── acceptance-and-backlog.md
│   └── adr/
│       ├── ADR-0001-arquitetura-em-camadas-javafx.md
│       ├── ADR-0002-contrato-provisorio-spectrum-v1.md
│       └── ADR-0003-estrategia-concorrencia-e-falhas-ui.md
├── fixtures/
│   ├── synthetic-spectrum-with-candidate.json
│   └── synthetic-spectrum-no-candidate.json
├── schemas/
│   └── spectrum-v1.schema.json
├── src/
│   ├── main/
│   │   ├── java/com/hydra21/observatory/
│   │   │   ├── domain/
│   │   │   ├── application/
│   │   │   ├── infrastructure/
│   │   │   └── presentation/
│   │   └── resources/com/hydra21/observatory/presentation/
│   │       ├── main-view.fxml
│   │       └── observatory.css
│   └── test/java/com/hydra21/observatory/
├── AGENTS.md
├── pom.xml
└── README.md
```

## Como Compilar, Testar e Executar

### 1. Compilar e executar testes JUnit 5

```bash
mvn clean test
```

### 2. Executar a aplicação desktop JavaFX

```bash
mvn javafx:run
```

Opcionalmente, é possível iniciar a aplicação já carregando uma fixture local via argumento:

```bash
mvn javafx:run -Djavafx.args="--file=fixtures/synthetic-spectrum-with-candidate.json"
```

### 3. Reproduzir sem candidato

```bash
mvn javafx:run -Djavafx.args="--file=fixtures/synthetic-spectrum-no-candidate.json"
```

## Contrato Provisório (`spectrum/v1`)

Definido em [`schemas/spectrum-v1.schema.json`](schemas/spectrum-v1.schema.json). Regras principais:

- `schema_version`: exatamente `"spectrum/v1"`
- `session_id`: string não vazia
- `source_kind`: `"synthetic"` ("Sintético") ou `"file_iq"` ("Arquivo I/Q processado", sem presumir origem astronômica real)
- `sample_rate_hz`: número finito positivo (Hz)
- `fft_size`: inteiro positivo (bins); deve coincidir com o comprimento de `offset_hz` e `power_db_relative`
- `offset_hz`: lista estritamente crescente de frequências relativas em Hz, com comprimento igual a `fft_size` (não confundir com frequência absoluta)
- `power_db_relative`: lista de comprimento igual a `fft_size`, em dB relativos à mediana espectral linear (não é dBm)
- `candidate_offset_hz`: número finito ou `null` (quando presente, marcado no gráfico sem confirmação de hidrogênio; quando nulo, exibe `"Sem candidato"`)
- `center_frequency_hz`: número finito positivo em Hz quando conhecida, ou `null` em banda base relativa

## Escopo e Limitações do IO-001

- Funciona 100% offline, sem Spring Boot, API web, nuvem, login, captura física, integração ao vivo ou SQLite.
- Não recalcula FFT nem altera nenhum valor científico lido do JSON.
- Catálogo persistente local e comparação entre sessões ficam para os próximos incrementos (ver [`docs/acceptance-and-backlog.md`](docs/acceptance-and-backlog.md)).
- Nota de governança: o *Documento Mestre / Caderno Técnico v0.1.0* não estava presente localmente neste diretório na pré-implementação; ver [`docs/architecture.md`](docs/architecture.md).
