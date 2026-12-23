# ADR-0001: Arquitetura em Camadas com Java 21, JavaFX, FXML e CSS

- **Status:** Aceito
- **Data:** 2026-12-22
- **Incremento:** IO-001

## Contexto

O Impossibles-Observatory precisa operar como instrumento científico desktop offline, com baixo acoplamento entre interface gráfica, regras de validação/catálogo e leitura de arquivos, mantendo dependências mínimas e fácil evolução para catálogo persistente e comparação de sessões.

## Decisão

1. Adotar arquitetura em quatro camadas: `domain`, `application`, `infrastructure` e `presentation`.
2. Utilizar Java 21, JavaFX `21.0.5`, Maven, Jackson `2.18.2` e JUnit 5 `5.11.3`, sem frameworks web/DI pesados (como Spring Boot).
3. Declarar a estrutura da interface em FXML (`main-view.fxml`) e sua estilização em CSS (`observatory.css`), mantendo o controlador enxuto e delegando formatação pura para `SpectrumFormatter`.

## Consequências

- **Positivas:** regras de domínio e validação são 100% testáveis em JUnit 5 sem inicializar o runtime JavaFX; troca futura de repositório (ex.: catálogo SQLite) não afeta o domínio nem a UI.
- **Trade-offs:** composição manual das dependências em `ObservatoryApp`, adequada ao escopo enxuto e determinístico do instrumento desktop.
