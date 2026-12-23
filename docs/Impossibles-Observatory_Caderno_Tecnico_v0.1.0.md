# Impossibles-Observatory
## Caderno Técnico — Painel desktop e histórico de observações

| Controle | Informação |
|---|---|
| ID | RA21-CT-003 |
| Versão | 0.1.0 |
| Data | 22/12/2026 |
| Estado | Proposta para revisão |
| Linguagem | Java desktop |
| Documento superior | RA21-DM-001, v0.1.0 |
| Marco | M4/M5 |

## 1. Missão e delimitação

Disponibilizar uma aplicação desktop local para administrar sessões, consultar histórico, visualizar espectros calculados pelo SpaceGhost e acompanhar a execução dos processos externos com rastreabilidade. É a central operacional da estação, não um driver SDR nem um algoritmo de DSP. Nenhuma API remota ou nuvem obrigatória no MVP.

### Objetivos específicos

| ID | Objetivo | Evidência |
|---|---|---|
| IO-OBJ-01 | Centralizar acesso às observações e análises. | Catálogo local consultável por filtros e IDs. |
| IO-OBJ-02 | Explicar o resultado sem recalcular a ciência. | Gráfico, unidades, origem, qualidade e razões iguais às saídas do Spectrum. |
| IO-OBJ-03 | Coordenar processos locais com controle de falhas. | Jobs assíncronos, cancelamento, logs, estados e recuperação. |
| IO-OBJ-04 | Manter histórico e rastreabilidade. | Reprocessamentos distintos ligados à mesma entrada; exportação. |
| IO-OBJ-05 | Oferecer ambiente prático de estudo científico. | Detalhes experimentais, anotações, comparação condicionada e relatórios. |

## 2. Tecnologias propostas

- Java 21 e JavaFX; aplicação desktop com arquitetura modular, sem Spring Boot obrigatório. JavaFX Charts inicialmente, com avaliação de desempenho; não acoplar domínio a componentes visuais.
- Maven, JUnit 5, testes de integração SQLite; Jackson ou equivalente para JSON, parser CSV mantido, JDBC.
- SQLite como índice embarcado com migrações SQL e controle de transações. Escolher driver, ferramenta de migrations e dependências após verificar versões/licenças. Dados brutos não ficam no banco.
- java.nio.file para I/O segura; ProcessBuilder com argumentos separados; ExecutorService controlado para trabalho assíncrono; java.time/Instant para UTC.
- SLF4J e implementação de logging candidata; empacotamento desktop via jpackage após validação da distribuição. Alvos propostos Linux x86_64/macOS ARM64.
- Não introduzir servidor HTTP, WebSocket, Kafka, broker, autenticação distribuída ou container desktop sem necessidade medida.

## 3. Arquitetura lógica

```mermaid
flowchart TB
  UI[JavaFX Views / Controllers / ViewModels]
  APP[Application Services]
  DOM[Domain: Session, Analysis, Job, Note]
  PORT[Ports: Catalog, PackageReader, ProcessRunner, Exporter]
  CAT[SQLite Adapter]
  FS[Filesystem Adapter]
  PROC[Local Process Adapter]
  EXP[Export Adapter]
  CAP[Herculoids-Capture]
  SG[SpaceGhost-Spectrum]
  UI --> APP
  APP --> DOM
  APP --> PORT
  CAT -. implementa .-> PORT
  FS -. implementa .-> PORT
  PROC -. implementa .-> PORT
  EXP -. implementa .-> PORT
  PROC --> CAP
  PROC --> SG
```

Pragmatismo: camadas apresentação/aplicação/domínio/infraestrutura, não criar classes vazias por formalismo. Serviços orquestram operações, domínio protege invariantes do catálogo, adapters manipulam persistência/CLI. Versionar contratos sob Documento Mestre.

| Componente | Responsabilidade |
|---|---|
| SessionCatalogService | Importar e consultar sessões/análises com IDs estáveis, deduplicar e reconciliar. |
| PackageValidationService | Validar schema, paths, status, integridade e compatibilidade das versões. |
| ObservationQueryService | Consultar filtros, paginação, detalhe, contagens e disponibilidade. |
| SpectrumViewService | Carregar produtos espectrais e máscaras com unidades; não recalcular PSD/detector. |
| JobCoordinator | Preparar processos, iniciar, acompanhar, cancelar e recuperar estados. |
| ProcessRunnerPort | Execução segura, stdout/stderr drenados, exit code e cancelamento. |
| ComparisonService | Validar compatibilidade de análises e mostrar motivos de ressalva (pós-MVP). |
| ExportService | Exportar referências, qualidade, resultados, parâmetros e limitações. |
| NotesService | Anotações separadas dos artefatos científicos e auditáveis. |

## 4. Estrutura proposta de repositório

```text
Impossibles-Observatory/
  pom.xml
  src/main/java/br/com/alexsoares/impossibles/
    presentation/
      controller/
      viewmodel/
    application/
      service/
      dto/
    domain/
      model/
      repository/
      exception/
    infrastructure/
      persistence/
      packageio/
      process/
      export/
      config/
  src/main/resources/
    views/
    styles/
    db/migration/
  src/test/java/
  docs/
    architecture/
    workflows/
    adr/
  README.md
  AGENTS.md
  CHANGELOG.md
```

A nomenclatura de pacote é provisória. Views FXML são candidatas; poderá ser escolhida composição Java após ADR, sem impactar domínio.

## 5. Experiência do usuário

### Tela 1 — Observações

Tabela paginada ou virtualizada: ID, origem, início da aquisição (ou desconhecido), centro/taxa, status, qualidade, quantidade de análises. Filtros por origem, período e status. Ações essenciais: importar pacote, abrir, criar/reproduzir sessão e consultar jobs. Não mostrar “detecções reais” nas métricas se a origem for sintética.

### Tela 2 — Detalhe da sessão

Resumo de proveniência, metadados, segmentos, hashes e disponibilidade; abas de análises, eventos/logs e anotações. Lista de análises com execução, versão, configuração, qualidade e resultado. Reprocessar cria novo ID; o usuário escolhe configuração validada.

### Tela 3 — Espectro e evidência

Gráfico com eixo de frequência e unidade explícita de potência/PSD relativa, marcações de candidatos, gaps/máscaras e dados de referência. Mostrar centro da captura, frequência de repouso, referência de frequência, correção, parâmetros de FFT e limiares. Mostrar avisos e limitações ao lado do resultado. Alternância linear/logarítmica só quando os valores originais e metadados permitirem conversão correta; não misturar dB e potência linear.

Zoom, navegação e redução visual de pontos permitidos como apresentação; se reduzidos, indicar e manter os dados completos para exportação. Picos, lacunas e máscaras não podem desaparecer por amostragem visual enganosa. O gráfico não implementa novo detector.

### Tela 4 — Execuções

Jobs pendentes/ativos/terminais, horário UTC/local rotulado, progresso quando conhecido, status, console limitado e ações de cancelar/repetir. Erro não recarrega resultado antigo como se fosse atual. Lista histórica permanece disponível.

### Tela 5 — Comparação e exportação

MVP: exportar relatório técnico e referências da sessão/análise selecionada. Pós-MVP: comparar análises com verificação de unidade, normalização, referência de frequência, origem e qualidade, destacando diferenças de FFT, espaçamento, janela, condições e período. Não sobrepor grandezas incomparáveis sem explicitar restrição. Exportação não cria validação científica adicional.

## 6. Modelo de persistência proposto

| Tabela | Campos essenciais |
|---|---|
| observation_session | session_id PK, origin, capture_status, acquisition_start_utc nullable, center_frequency_hz nullable, sample_rate_hz nullable, manifest_relpath, manifest_sha256, integrity_status, imported_at |
| analysis_run | analysis_id PK, session_id FK, status, quality_status, detection_status, created_at, config_sha256, manifest_relpath, manifest_sha256, software_version |
| artifact_reference | artifact_id PK, session_id FK, analysis_id FK nullable para bruto, role, relative_path, sha256, byte_count, media_type |
| process_job | job_id PK, session_id FK nullable, analysis_id FK nullable, job_type, status, started_at, ended_at, exit_code, log_ref, error_code |
| observation_note | note_id PK, session_id FK, analysis_id FK nullable, content, created_at, updated_at |

Indicadores e candidatos consultados dos produtos ou indexados apenas como cache reconstruível. Banco não persiste séries I/Q. Indicar sessão ausente/caminho movido/hash modificado, sem apagar histórico por falha de disponibilidade. Reimportação de mesmo ID/hash é idempotente; ID igual com hash diferente exige investigação, nunca substituir automaticamente. SQLite guarda o índice e anotações locais; backup contempla ambos.

## 7. Fluxos e casos de uso

```mermaid
sequenceDiagram
  actor U as Usuário
  participant V as JavaFX
  participant A as JobCoordinator
  participant S as SpaceGhost
  participant F as Pacote de análise
  participant C as Catálogo SQLite
  U->>V: reprocessar sessão
  V->>A: iniciar job(config, session_id)
  A->>C: registrar job pendente
  A->>S: executar em processo local
  S->>F: gravar derivados e manifesto
  S-->>A: estado/exit code
  A->>F: validar resultado
  A->>C: reconciliar análise e finalizar job
  C-->>V: atualizar histórico
  V-->>U: exibir novo resultado ou erro
```

| ID | Caso / requisito | Critério de aceite |
|---|---|---|
| IO-RF-01 | Importar pacote | Schema/paths/hash validados; indexação transacional; idempotência por identidade e hash. |
| IO-RF-02 | Listar e consultar histórico | Filtros consistentes; estados/origem visíveis; sessões distintas não conflacionadas. |
| IO-RF-03 | Visualizar espectro | Eixos, unidade, candidatos e máscaras correspondem ao produto; origem e qualidade visíveis. |
| IO-RF-04 | Iniciar replay/análise local | Argumentos validados, processo assíncrono, status e logs. Novos IDs por tentativa. |
| IO-RF-05 | Cancelar/administrar falhas | Estado terminal correto, nenhuma reapresentação de resultado antigo como novo. |
| IO-RF-06 | Reprocessar | Bruto inalterado, histórico original preservado e configuração identificável. |
| IO-RF-07 | Exportar relatório | IDs, hashes, método, unidade, configurações, qualidade, candidatos e limitações rastreáveis; formato inicial MD/CSV e PDF futuro se necessário. |
| IO-RF-08 | Anotar | Conteúdo local associado à sessão/análise, sem modificar produtos científicos. |
| IO-RF-09 | Comparar (pós-MVP) | Avisar incompatibilidades e não presumir equivalência científica. |

## 8. Concorrência, segurança e recuperação

- Thread JavaFX dedicada à UI; leitura, hashing, consultas extensas e processos externos no executor de background. Atualizar UI pelos mecanismos apropriados do toolkit, sem bloquear eventos.
- Limite de jobs concorrentes configurável (inicialmente 1 para processamento, proposta). Drenar stdout/stderr separadamente, evitar deadlock, limitar volume de logs e guardar referência ao arquivo.
- Passar argumentos por lista, nunca interpolar entrada em shell. Executáveis e diretórios configurados, validação de paths normalizados, recusar escape do diretório e links simbólicos inesperados.
- Validar versão e tamanho de CSV/JSON antes de ler; não executar scripts existentes em pacotes importados.
- Cancelamento cooperativo quando suportado, prazo e escalonamento documentados; process termination não prova finalização limpa. Verificar manifesto final e exit code.
- Reinício após falha: reconciliar jobs não terminais com estado do processo e pacotes no disco, não presumir sucesso. Catalogar somente produtos finalizados e íntegros.
- Evitar mostrar progresso percentual inventado. Usar estado indeterminado quando total desconhecido.
- Preservar dados anteriores em seleção rápida ou falhas: limpar a visualização dependente e indicar seleção carregando/erro.

## 9. Testes e aceite

| Teste | Cenário | Aceite |
|---|---|---|
| IO-T01 | Pacote válido e reimportação | Uma sessão; IDs e hashes preservados; sem duplicidade. |
| IO-T02 | ID igual/hash diferente | Conflito explícito, histórico original não substituído. |
| IO-T03 | Manifesto/trajeto inválido | Importação rejeitada, sem efeitos fora do workspace. |
| IO-T04 | Espectro conhecido | Eixo/valores/unidades iguais ao CSV e metadados; máscaras visíveis. |
| IO-T05 | Origem sintética | Rótulo persistente no painel/exportação; sem atribuição astronômica. |
| IO-T06 | Job de sucesso/falha/cancelamento | Estado correto; sem bloqueio de UI; exit code/logs rastreáveis. |
| IO-T07 | Alterar rapidamente seleção | Não exibir dados da sessão/análise anterior como atuais. |
| IO-T08 | Reprocessar com nova configuração | Duas análises e referências distintas ao mesmo bruto; nenhum overwrite. |
| IO-T09 | Mover/remover arquivo | Informar indisponibilidade; manter metadados; não inventar gráfico. |
| IO-T10 | Exportar | Artefatos/IDs/limitações conferidos contra fonte; relatório não promove candidato a confirmação. |
| IO-T11 | Reconstruir índice e backup de notas | Registros de artefatos recompostos e anotações recuperáveis do backup. |
| IO-T12 | Teste desktop integrado | Fixture → replay → análise → gráfico/exportação sem SDR; AC-10. |

## 10. Backlog e Definition of Done

| Item | Entrega | Dependência |
|---|---|---|
| IO-001 | Domínio do catálogo, SQLite, migrações e importação | RA21-002 |
| IO-002 | Observações, detalhe e gráfico | IO-001 / SG-004 |
| IO-003 | Jobs locais, estados e cancelamento | HC-004 / SG-004 |
| IO-004 | Histórico, reprocessamento, anotação e exportação | IO-002/003 |
| IO-005 | Testes integrados, UX e empacotamento local | IO-004 |
| IO-P01 | Comparabilidade e revisão de gráficos em escala | Depois de M5 |

Done em M4/M5: catálogo válido, resultados do Spectrum exibidos fielmente, jobs assíncronos e rastreáveis, histórico íntegro, relatório exportável, AC-09/10 e documentação de operação. ADRs locais: toolkit JavaFX/FXML, JDBC/migrações, rendering de séries longas, política de jobs, formato de exportação.

**Importante:** aplicação desktop proposta, sem código implementado nesta etapa. O painel é consumidor da evidência e não substitui a análise científica.
