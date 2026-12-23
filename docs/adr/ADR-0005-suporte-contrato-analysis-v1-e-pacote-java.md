# ADR-0005: Suporte Dual aos Contratos `analysis/1` e `spectrum/v1` e Preservação do Pacote Java

- **Status:** Aceito (consumidor Java; ratificação conjunta do contrato `analysis/1` com o produtor permanece em governança compartilhada)
- **Data:** 2026-12-23
- **Incremento:** IO-002.A

## Contexto

O `SpaceGhost-Spectrum` evoluiu nas entregas SG-004.1 e SG-004.2 e passou a publicar pacotes científicos completos sob o contrato proposto `analysis/1` (`analysis-manifest.json`, `spectrum.csv`, `quality.json`, `candidates.json`), preservando também o contrato provisório `spectrum/v1`. Além disso, o Caderno Técnico (`RA21-CT-003`, v0.1.0) adicionou posteriormente uma sugestão provisória de pacote `br.com.alexsoares.impossibles.*`, enquanto o projeto já estava implementado e homologado sob `com.hydra21.observatory.*`.

## Divergências Registradas entre `spectrum/v1` e `analysis/1`

| Dimensão | `spectrum/v1` (Legado) | `analysis/1` (Pacote Científico) |
|---|---|---|
| Estrutura | Arquivo JSON único (`spectrum.json`) | Diretório com 4 artefatos (`analysis-manifest.json`, `spectrum.csv`, `quality.json`, `candidates.json`) |
| Integridade | Sem hashes internos | `SHA-256` e `byte_count` obrigatórios para os 3 artefatos derivados no manifesto |
| Grandeza e escala | `power_db_relative` em `dB` relativos à mediana linear | `spectral_value` em **PSD linear** (`normalized_iq_power_per_hz`) |
| Máscaras | Não representadas | Coluna `is_valid` por bin em `spectrum.csv` + `mask_summary` em `quality.json` |
| Estados | Não separados | `operational_status` (`OK`/`DEGRADED`/`FAILED`) separado de `scientific_outcome` (`CANDIDATE`/`NO_CANDIDATE`/`INCONCLUSIVE`) |
| Candidatos | Único `candidate_offset_hz` (`number \| null`) | Lista estruturada em `candidates.json` (sempre vazia quando `scientific_outcome != CANDIDATE`) |
| Eixo de frequência | Sempre relativo (`offset_hz`) | Explícito via `frequency_axis_kind` (`relative_baseband_hz` ou `absolute_observed_hz`) |
| Estado operacional | Inexistente | Segregado em `.ops/{status,locks}/` fora do pacote científico |

## Decisão

1. **Suporte dual sem conversão silenciosa:** manter `JsonSpectrumRepository` + `LoadSpectrumUseCase` intactos para `spectrum/v1` e introduzir `AnalysisPackageRepository` + `AnalysisPackageReader` + `LoadAnalysisPackageUseCase` para `analysis/1`, unificados na UI pelo tipo discriminado `LoadedDataset`.
2. **Integridade sobre bytes originais (sem TOCTOU):** ler os bytes brutos de cada artefato referenciado respeitando limites explícitos de tamanho, validar `byte_count` e `SHA-256` diretamente sobre o `byte[]` lido e executar o parsing JSON/CSV a partir desse mesmo buffer validado.
3. **Segurança de filesystem:** recusar caminhos fora do diretório do pacote (*path traversal*), links simbólicos, auto-referência ao manifesto e qualquer arquivo sob diretórios operacionais (`.ops`) ou com extensão parcial/temporária.
4. **Fidelidade visual de unidades e máscaras:** nunca converter PSD linear em `dB` silenciosamente; no gráfico JavaFX de `analysis/1`, plotar apenas segmentos contíguos de bins com `is_valid == true`, criando lacunas reais nas regiões mascaradas.
5. **Preservação do pacote `com.hydra21.observatory`:** manter o namespace já consolidado nas entregas `IO-001` a `IO-001.C` (o próprio Caderno Técnico explicita que `br.com.alexsoares.impossibles` é provisório), evitando refatoração sem ganho funcional.

## Consequências

- **Positivas:** o `Impossibles-Observatory` consome integralmente os pacotes reais SG-004.1/SG-004.2 com garantia criptográfica e sem quebrar nenhuma fixture ou fluxo `spectrum/v1`, preparando a fundação limpa para persistência SQLite em `IO-002.B`.
- **Trade-offs:** o consumidor valida o contrato proposto `analysis/1` tal como publicado pelo produtor; alterações futuras no schema compartilhado continuarão exigindo revisão conjunta e versionamento formal.
