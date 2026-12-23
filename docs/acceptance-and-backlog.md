# Critérios de Aceite e Backlog — Impossibles-Observatory

## Critérios de Aceite — IO-001

| ID | Critério | Verificação |
|---|---|---|
| AC-01 | Compilar e executar o projeto via Maven (`mvn clean test`, `mvn javafx:run`). | Build Maven com JDK 21 e JavaFX 21.0.5 |
| AC-02 | Abrir fixture sintética válida com candidato e exibir gráfico (X: frequência relativa em Hz; Y: potência relativa em dB), sessão, origem, taxa de amostragem, FFT, frequência central e marcação do candidato sem confirmação de hidrogênio. | Testes JUnit + validação da GUI |
| AC-03 | Abrir fixture válida sem candidato (`candidate_offset_hz: null`) e sem frequência central (`center_frequency_hz: null`), exibindo `"Sem candidato"` e `"Não informada"`. | Testes JUnit + validação da GUI |
| AC-04 | Diferenciar visualmente dados `"Sintético"` (`synthetic`) de `"Arquivo I/Q processado"` (`file_iq`), rejeitando origens desconhecidas (incluindo `"observed"`). | Badge e série nomeada na UI + testes de domínio/infra/GUI |
| AC-05 | Rejeitar JSON malformado, versão incompatível (`schema_version != "spectrum/v1"`), listas de dimensões diferentes entre si ou diferentes de `fft_size`. | Testes JUnit (`JsonSpectrumRepositoryTest`, `SpectrumValidatorTest`) |
| AC-06 | Ao falhar leitura/validação na UI, exibir mensagem clara de erro e limpar o gráfico/metadados anteriores (nunca manter sessão anterior como se fosse resultado novo). | Lógica em `MainController` (`clearDisplayedSpectrum` no `setOnFailed`) |
| AC-07 | Executar leitura e validação fora da JavaFX Application Thread e atualizar a interface exclusivamente na JavaFX Application Thread. | `javafx.concurrent.Task` + `ExecutorService` daemon em `MainController` |

## Backlog Próximos Incrementos (Fora do Escopo IO-001)

- **IO-002 — Integração Offline com Artefatos Reais do SpaceGhost-Spectrum:** validar abertura de espectros reais exportados pelo SpaceGhost-Spectrum (incluindo espectros com milhares de bins FFT e otimização de renderização/decimação apenas visual se necessário, preservando dados brutos).
- **IO-003 — Catálogo Local Persistente (SQLite):** indexar sessões importadas localmente com metadados, tags e notas de observação, mantendo regras de catálogo na camada `application` e adaptador SQLite em `infrastructure`.
- **IO-004 — Comparação de Sessões:** sobreposição e inspeção lado a lado de múltiplos espectros (por exemplo, sessões sintéticas vs. observadas ou janelas temporais distintas).
- **IO-005 — Inspeção Interativa de Gráfico:** zoom, pan e cursor de leitura exata de `(offset_hz, power_db_relative)` sem alterar os dados subjacentes.
