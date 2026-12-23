# ADR-0004: Harmonização do Contrato `spectrum/v1` com o SpaceGhost-Spectrum (IO-001.C)

- **Status:** Aceito
- **Data:** 2026-12-22
- **Incremento:** IO-001.C (atualiza ADR-0002)

## Contexto

Durante a homologação IO-001.V com artefatos reais do `SpaceGhost-Spectrum`, foram identificadas três diferenças de contrato entre o produtor Python e o consumidor Java:

1. `source_kind`: Python exporta `synthetic` (SG-001) e `file_iq` (SG-002 / SigMF CU8), enquanto o Java aceitava `synthetic` e `observed`.
2. Comprimento dos vetores: Python garante `len(offset_hz) == len(power_db_relative) == fft_size`, enquanto o Java validava apenas `offset_hz.size() == power_db_relative.size()`.
3. `center_frequency_hz`: Python especifica `number | null` (finito), enquanto o Java restringe a `> 0` finito quando não nulo.

## Decisão

1. **Alinhar `SourceKind` a `synthetic` e `file_iq`:**
   - Remover `OBSERVED` sem manter `"observed"` como alias silencioso de `"file_iq"`.
   - Verificado que não havia dependência externa de `"observed"` no ecossistema (apenas testes e recursos internos do próprio `Impossibles-Observatory`).
   - Exibir `"file_iq"` na interface como **"Arquivo I/Q processado"**, evitando presumir que todo arquivo I/Q represente observação astronômica real.
2. **Alinhar quantidade de pontos ao `fft_size`:**
   - Exigir `offset_hz.size() == power_db_relative.size() == fft_size` em `SpectrumValidator` e atualizar as fixtures locais para respeitar essa invariante.
3. **Manter `center_frequency_hz > 0` quando não nulo:**
   - Preservar a restrição no Java sem alterar sua semântica: uma frequência central de RF conhecida é fisicamente positiva em Hz; em simulações ou arquivos em banda base sem sintonia RF, o produtor envia `null` (comprovado nos artefatos reais SG-001 e SG-002). Caso um futuro contrato introduza frequência de RF igual a zero explicitamente, a revisão deverá ser feita de forma conjunta.

## Consequências

- **Positivas:** interoperabilidade plena de leitura offline entre `Impossibles-Observatory` e todas as saídas reais SG-001 e SG-002 do `SpaceGhost-Spectrum`, com contrato determinístico antes da introdução de persistência SQLite.
- **Trade-offs:** arquivos legados que eventualmente utilizassem `"observed"` ou fixtures com `fft_size` diferente do número de pontos são agora rejeitados explicitamente.
