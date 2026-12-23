# ADR-0002: Contrato Provisório Offline `spectrum/v1`

- **Status:** Aceito
- **Data:** 2026-12-22
- **Incremento:** IO-001

## Contexto

O Impossibles-Observatory não se conecta ao vivo a processos C++ ou Python no incremento IO-001. A troca de dados com o SpaceGhost-Spectrum (Python) ocorre via arquivos JSON locais.

## Decisão

1. Fixar o contrato `spectrum/v1` em `schemas/spectrum-v1.schema.json` com validação rigorosa em `SpectrumValidator`:
   - `schema_version` exatamente `"spectrum/v1"`;
   - `source_kind` restrito a `"synthetic"` ou `"observed"`;
   - `sample_rate_hz > 0` finito e `fft_size > 0` inteiro (rejeitando decimais via `ACCEPT_FLOAT_AS_INT = false`);
   - `offset_hz` estritamente crescente e com a mesma dimensão que `power_db_relative`, todos finitos;
   - `candidate_offset_hz` e `center_frequency_hz` opcionais (`null` permitido).
2. Preservar todos os valores científicos inalterados, sem recálculo de FFT e sem conversão implícita de `offset_hz` para frequência absoluta.
3. Aceitar propriedades adicionais desconhecidas no parser Jackson (`FAIL_ON_UNKNOWN_PROPERTIES = false`) para não quebrar compatibilidade caso futuros exportadores Python adicionem metadados informativos no mesmo `spectrum/v1`, mantendo a validação estrita de todos os campos do contrato.

## Consequências

- **Positivas:** segurança científica contra arquivos corrompidos, versões incompatíveis ou listas desalinhadas; transição direta para arquivos reais do SpaceGhost-Spectrum.
- **Trade-offs:** qualquer mudança incompatível de campos exigirá nova versão de schema (`spectrum/v2`) e adaptador explícito.
