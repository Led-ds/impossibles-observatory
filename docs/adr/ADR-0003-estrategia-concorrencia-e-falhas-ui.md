# ADR-0003: Concorrência em Leitura de Arquivos e Tratamento Seguro de Erros na UI

- **Status:** Aceito
- **Data:** 2026-12-22
- **Incremento:** IO-001

## Contexto

Arquivos de espectro podem crescer em tamanho conforme o tamanho da FFT e não devem bloquear a JavaFX Application Thread durante leitura em disco, parsing JSON e validação. Além disso, em um instrumento científico, manter um gráfico anterior visível após uma tentativa falha de abrir outro arquivo induz erro de interpretação operacional.

## Decisão

1. Executar `LoadSpectrumUseCase.execute(Path)` em uma `javafx.concurrent.Task<Spectrum>` submetida a um `ExecutorService` single-thread daemon dedicado.
2. Aplicar renderização de sucesso e tratamento de erro exclusivamente nos callbacks `setOnSucceeded` e `setOnFailed` (executados na JavaFX Application Thread).
3. No callback `setOnFailed`, limpar imediatamente o gráfico, os metadados e o badge de origem (`clearDisplayedSpectrum`) antes de exibir o banner de erro.

## Consequências

- **Positivas:** interface responsiva, respeito estrito ao modelo de threading do JavaFX e garantia visual de que nenhum dado antigo permanece na tela após falha.
- **Trade-offs:** carregamento sequencial de um arquivo por vez (botão "Abrir espectro" temporariamente desabilitado durante a leitura), o que é intencional para evitar condições de corrida na tela.
