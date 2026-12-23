package com.hydra21.observatory.domain;

import java.util.List;
import java.util.Optional;

/**
 * Entidades imutáveis do catálogo persistente de sessões, análises e referências a artefatos.
 *
 * <p>Mantém separação explícita entre instante de aquisição/análise e instante de importação,
 * bem como entre identidade fornecida pelo produtor ({@code analysis/1}) e identidade local
 * derivada de hash de conteúdo ({@code spectrum/v1}).</p>
 */
public final class CatalogModels {

    private CatalogModels() {
    }

    /**
     * Origem da chave {@code analysis_id} no catálogo.
     */
    public enum IdentityOrigin {
        /** Identificador fornecido explicitamente pelo produtor ({@code analysis/1}). */
        PRODUCER,
        /** Identificador local determinístico derivado do SHA-256 do arquivo legado {@code spectrum/v1}. */
        LOCAL_CONTENT_HASH
    }

    /**
     * Sessão de observação/experimento catalogada (pode possuir múltiplas análises).
     */
    public record CatalogSession(
            String sessionId,
            SourceKind scientificOrigin,
            Optional<String> sourceSessionRef,
            Optional<String> acquisitionStartUtc,
            Optional<Double> centerFrequencyHz,
            double sampleRateHz,
            Optional<String> captureManifestSha256,
            Optional<String> rawDataSha256,
            String firstImportedAtUtc,
            String lastUpdatedAtUtc
    ) {
    }

    /**
     * Execução de análise catalogada vinculada a uma {@link CatalogSession}.
     */
    public record CatalogAnalysisEntry(
            String analysisId,
            String sessionId,
            String contractVersion,
            IdentityOrigin identityOrigin,
            Optional<String> producerAnalysisId,
            SourceKind scientificOrigin,
            Optional<String> ingestionModality,
            Optional<String> sourceSessionRef,
            Optional<OperationalStatus> operationalStatus,
            ScientificOutcome scientificOutcome,
            Optional<Boolean> scientificallyValid,
            double sampleRateHz,
            int fftSize,
            Optional<Double> centerFrequencyHz,
            FrequencyAxisKind frequencyAxisKind,
            String units,
            int candidateCount,
            Optional<String> createdAtUtc,
            Optional<String> completedAtUtc,
            String importedAtUtc,
            String contentSha256,
            Optional<String> configSha256,
            Optional<String> softwareName,
            Optional<String> softwareVersion,
            Optional<String> windowName,
            Optional<String> estimatorVersion,
            Optional<String> detectorVersion,
            Optional<Double> binSpacingHz,
            Optional<Integer> validWindows,
            Optional<String> frequencyReference,
            Optional<String> dopplerCorrection,
            String packageRelpath
    ) {
    }

    /**
     * Referência a um artefato científico armazenado no diretório local controlado pelo catálogo.
     */
    public record CatalogArtifactRef(
            String analysisId,
            String sessionId,
            String role,
            String relativePath,
            String sha256,
            long byteCount,
            String mediaType
    ) {
    }

    /**
     * Resultado explícito de uma tentativa de importação ao catálogo.
     */
    public record ImportResult(
            Status status,
            CatalogAnalysisEntry entry,
            String message
    ) {
        public enum Status {
            IMPORTED,
            DUPLICATE_IGNORED
        }
    }

    /**
     * Resumo da reconciliação executada na inicialização para importações interrompidas.
     */
    public record RecoveryReport(
            int removedStagingRecords,
            int cleanedStagingDirectories,
            int cleanedOrphanPublishedPackages,
            List<String> skippedUnknownEntries,
            List<String> untrackedPublishedPackages
    ) {
        public RecoveryReport {
            skippedUnknownEntries = skippedUnknownEntries == null ? List.of() : List.copyOf(skippedUnknownEntries);
            untrackedPublishedPackages = untrackedPublishedPackages == null ? List.of() : List.copyOf(untrackedPublishedPackages);
        }
    }
}
