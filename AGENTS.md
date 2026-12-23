# AGENTS.md — Impossibles-Observatory (Hydra21)

Diretrizes operacionais e arquiteturais para desenvolvimento assistido neste repositório.

## Identidade e Escopo

- **Projeto:** `Impossibles-Observatory`, instrumento científico desktop offline do ecossistema **Hydra21**.
- **Diretório exclusivo:** `~/Documentos/workspace/Hydra21/impossibles-observatory`. Não alterar projetos irmãos nem executar deploy/publicação externa sem solicitação explícita.
- **Princípio científico:** o aplicativo é um instrumento de inspeção e catalogação; **nunca** recalcular FFT, normalizar ou alterar valores científicos recebidos do contrato JSON, confundir `offset_hz` (frequência relativa) com frequência absoluta ou afirmar confirmação física de hidrogênio (21 cm) a partir de um candidato espectral.

## Arquitetura em Camadas

1. `com.hydra21.observatory.domain`: entidades imutáveis (`Spectrum`, `SourceKind`), exceções (`SpectrumException`, `SpectrumValidationException`) e regras puras de validação (`SpectrumValidator`). Sem dependências de JavaFX ou Jackson.
2. `com.hydra21.observatory.application`: portas (`SpectrumRepository`) e casos de uso (`LoadSpectrumUseCase`). Sem dependências de JavaFX ou Jackson.
3. `com.hydra21.observatory.infrastructure`: adaptadores de leitura local (`JsonSpectrumRepository`, `SpectrumDto`) usando Jackson.
4. `com.hydra21.observatory.presentation`: interface JavaFX (`ObservatoryApp`, `MainController`, `SpectrumFormatter`) organizada com FXML (`main-view.fxml`) e CSS (`observatory.css`).

## Regras de Contrato, Interface e Concorrência

- Contrato vigente `spectrum/v1` alinhado ao `SpaceGhost-Spectrum`: `source_kind` aceita exclusivamente `"synthetic"` ("Sintético") e `"file_iq"` ("Arquivo I/Q processado", sem presumir origem astronômica real); não introduzir aliases silenciosos.
- `offset_hz` e `power_db_relative` devem ter comprimento exatamente igual a `fft_size`.
- Leitura de disco e validação devem ocorrer fora da JavaFX Application Thread (`javafx.concurrent.Task`) com proteção contra sobrescrita por resultados obsoletos em trocas rápidas de arquivos.
- Toda atualização de nós JavaFX deve ocorrer exclusivamente na JavaFX Application Thread.
- Em caso de erro ao abrir ou validar um arquivo, limpar o gráfico e os metadados anteriores imediatamente — nunca exibir dados de uma sessão anterior como resultado de uma abertura que falhou.
- Diferenciar visualmente `synthetic` ("Sintético") de `file_iq` ("Arquivo I/Q processado").

## Padrão de Documentação do Código

- Escrever comentários técnicos curtos e objetivos em **português do Brasil** nas classes e métodos relevantes.
- Usar **Javadoc** para documentar responsabilidades de classes, contratos de interfaces e métodos com regras importantes.
- Documentar especialmente: validações de domínio/contrato, unidades de medida (`Hz`, `dB` relativos à mediana, `bins`), concorrência/threading JavaFX, tratamento de erros e decisões arquiteturais não triviais.
- Evitar comentários redundantes em getters, setters e operações autoexplicativas.
- Não realizar refatorações desnecessárias apenas para incluir comentários.

## Restrições do Incremento Atual (IO-001 / IO-001.C)

Não introduzir sem solicitação formal de próximo incremento:
- Spring Boot, servidores HTTP/web, serviços de nuvem ou autenticação/login;
- Captura física de rádio/SDR ou integração em tempo real com C++ ou Python;
- Persistência SQLite, histórico, comparação de sessões ou processamento científico/FFT.

## Comandos Padrão

- Compilar e testar (headless): `mvn clean test`
- Compilar e testar incluindo GUI JavaFX (Xvfb): `xvfb-run -a mvn clean test`
- Executar GUI: `mvn javafx:run`
