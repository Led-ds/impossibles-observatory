package com.hydra21.observatory.application;

import com.hydra21.observatory.domain.AnalysisPackage;
import com.hydra21.observatory.domain.CatalogConflictException;
import com.hydra21.observatory.domain.CatalogModels;
import com.hydra21.observatory.domain.FrequencyAxisKind;
import com.hydra21.observatory.domain.ScientificOutcome;
import com.hydra21.observatory.domain.Spectrum;
import com.hydra21.observatory.domain.SpectrumException;

import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Serviço de aplicação responsável por importação idempotente, detecção de conflitos,
 * verificação de integridade, recuperação de falhas e consulta ao catálogo persistente.
 *
 * <p>Reutiliza integralmente os validadores homologados em IO-002.A e garante que os mesmos
 * bytes validados em memória sejam preservados no {@link ArtifactStore}.</p>
 */
public class CatalogService {

    /**
     * Porta auxiliar para leitura de {@code analysis/1} devolvendo o agregado validado e os bytes originais exatos.
     */
    public interface RawAnalysisLoader {
        ValidatedAnalysisBytes loadWithRawBytes(Path selectedPath);
    }

    /**
     * Porta auxiliar para leitura de {@code spectrum/v1} devolvendo a entidade validada e os bytes originais exatos.
     */
    public interface RawSpectrumLoader {
        ValidatedSpectrumBytes loadWithRawBytes(Path filePath);
    }

    public record ValidatedAnalysisBytes(AnalysisPackage analysisPackage, Map<String, byte[]> rawFiles) {
    }

    public record ValidatedSpectrumBytes(Spectrum spectrum, byte[] rawBytes, String sha256) {
    }

    private final CatalogRepository catalogRepository;
    private final ArtifactStore artifactStore;
    private final RawAnalysisLoader rawAnalysisLoader;
    private final RawSpectrumLoader rawSpectrumLoader;
    private final LoadAnalysisPackageUseCase loadAnalysisPackageUseCase;
    private final LoadSpectrumUseCase loadSpectrumUseCase;

    public CatalogService(
            CatalogRepository catalogRepository,
            ArtifactStore artifactStore,
            RawAnalysisLoader rawAnalysisLoader,
            RawSpectrumLoader rawSpectrumLoader,
            LoadAnalysisPackageUseCase loadAnalysisPackageUseCase,
            LoadSpectrumUseCase loadSpectrumUseCase
    ) {
        this.catalogRepository = Objects.requireNonNull(catalogRepository, "catalogRepository não pode ser nulo");
        this.artifactStore = Objects.requireNonNull(artifactStore, "artifactStore não pode ser nulo");
        this.rawAnalysisLoader = Objects.requireNonNull(rawAnalysisLoader, "rawAnalysisLoader não pode ser nulo");
        this.rawSpectrumLoader = Objects.requireNonNull(rawSpectrumLoader, "rawSpectrumLoader não pode ser nulo");
        this.loadAnalysisPackageUseCase = Objects.requireNonNull(loadAnalysisPackageUseCase, "loadAnalysisPackageUseCase não pode ser nulo");
        this.loadSpectrumUseCase = Objects.requireNonNull(loadSpectrumUseCase, "loadSpectrumUseCase não pode ser nulo");
    }

    /**
     * Reconcilia registros em {@code STAGING} no SQLite e diretórios temporários órfãos ao iniciar a aplicação.
     */
    public CatalogModels.RecoveryReport reconcileOnStartup() {
        int removedRows = catalogRepository.removeOrphanStagingRecords();
        Set<String> committedRelpaths = catalogRepository.listAllAnalyses().stream()
                .map(CatalogModels.CatalogAnalysisEntry::packageRelpath)
                .collect(Collectors.toSet());
        CatalogModels.RecoveryReport fsReport = artifactStore.reconcileInterruptedStaging(committedRelpaths);
        return new CatalogModels.RecoveryReport(
                removedRows,
                fsReport.cleanedStagingDirectories(),
                fsReport.cleanedOrphanPublishedPackages(),
                fsReport.skippedUnknownEntries(),
                fsReport.untrackedPublishedPackages()
        );
    }

    /**
     * Importa um pacote científico {@code analysis/1} de forma idempotente e segura.
     *
     * <p>Preserva o {@code analysis_id} do produtor; reimportação idêntica retorna
     * {@code DUPLICATE_IGNORED}; mesmo {@code analysis_id} com hash divergente lança
     * {@link CatalogConflictException} sem sobrescrever registros ou arquivos.</p>
     */
    public CatalogModels.ImportResult importAnalysisPackage(Path selectedPath) {
        ValidatedAnalysisBytes validated = rawAnalysisLoader.loadWithRawBytes(selectedPath);
        AnalysisPackage pkg = validated.analysisPackage();
        String analysisId = pkg.analysisId();
        String nowUtc = Instant.now().toString();

        // Verificação rápida de idempotência ou conflito antes de tocar o sistema de arquivos.
        Optional<CatalogModels.ImportResult> precheck = checkExistingAnalysis(analysisId, pkg.manifestSha256(), validated.rawFiles());
        if (precheck.isPresent()) {
            return precheck.get();
        }

        String packageRelpath = "packages/analysis-v1/" + analysisId;
        CatalogModels.CatalogSession session = new CatalogModels.CatalogSession(
                pkg.sessionId(),
                pkg.provenance().scientificOrigin(),
                Optional.of(pkg.provenance().sourceSessionRef()),
                Optional.empty(), // analysis/1 não informa utc_start de aquisição; preservado como desconhecido.
                pkg.references().centerFrequencyHz(),
                pkg.parameters().sampleRateHz(),
                pkg.provenance().captureManifestSha256(),
                pkg.provenance().rawDataSha256(),
                nowUtc,
                nowUtc
        );

        CatalogModels.CatalogAnalysisEntry entry = new CatalogModels.CatalogAnalysisEntry(
                analysisId,
                pkg.sessionId(),
                pkg.schemaVersion(),
                CatalogModels.IdentityOrigin.PRODUCER,
                Optional.of(analysisId),
                pkg.provenance().scientificOrigin(),
                Optional.ofNullable(pkg.provenance().ingestionModality()),
                Optional.of(pkg.provenance().sourceSessionRef()),
                Optional.of(pkg.operationalStatus()),
                pkg.scientificOutcome(),
                Optional.of(pkg.quality().scientificallyValid()),
                pkg.parameters().sampleRateHz(),
                pkg.parameters().fftSize(),
                pkg.references().centerFrequencyHz(),
                pkg.references().frequencyAxisKind(),
                pkg.parameters().units(),
                pkg.candidates().size(),
                Optional.of(pkg.createdAtUtc()),
                Optional.of(pkg.completedAtUtc()),
                nowUtc,
                pkg.manifestSha256(),
                Optional.of(pkg.parameters().configSha256()),
                Optional.of(pkg.provenance().softwareName()),
                Optional.of(pkg.provenance().softwareVersion()),
                Optional.of(pkg.parameters().windowName()),
                Optional.of(pkg.parameters().estimatorVersion()),
                Optional.of(pkg.parameters().detectorVersion()),
                Optional.of(pkg.parameters().binSpacingHz()),
                Optional.of(pkg.parameters().validWindows()),
                Optional.of(pkg.references().frequencyReference()),
                Optional.of(pkg.references().dopplerCorrection()),
                packageRelpath
        );

        List<CatalogModels.CatalogArtifactRef> artifactRefs = new ArrayList<>();
        byte[] manifestBytes = validated.rawFiles().get(LoadAnalysisPackageUseCase.MANIFEST_FILE_NAME);
        artifactRefs.add(new CatalogModels.CatalogArtifactRef(
                analysisId,
                pkg.sessionId(),
                "MANIFEST",
                packageRelpath + "/" + LoadAnalysisPackageUseCase.MANIFEST_FILE_NAME,
                pkg.manifestSha256(),
                manifestBytes.length,
                "application/json"
        ));
        for (AnalysisPackage.ArtifactIntegrity artifact : pkg.artifacts()) {
            artifactRefs.add(new CatalogModels.CatalogArtifactRef(
                    analysisId,
                    pkg.sessionId(),
                    roleForAnalysisArtifact(artifact.path()),
                    packageRelpath + "/" + artifact.path(),
                    artifact.sha256(),
                    artifact.byteCount(),
                    artifact.mediaType()
            ));
        }

        return executeStagedImport("analysis-v1", session, entry, artifactRefs, validated.rawFiles());
    }

    /**
     * Importa um espectro legado {@code spectrum/v1} usando identidade local determinística baseada
     * no SHA-256 dos bytes originais ({@code legacy-v1-<16hex>}), sem fabricar {@code producer_analysis_id}.
     */
    public CatalogModels.ImportResult importSpectrumV1(Path spectrumJsonPath) {
        ValidatedSpectrumBytes validated = rawSpectrumLoader.loadWithRawBytes(spectrumJsonPath);
        Spectrum spectrum = validated.spectrum();
        String localAnalysisId = "legacy-v1-" + validated.sha256().substring(0, 16);
        String nowUtc = Instant.now().toString();

        Map<String, byte[]> files = new LinkedHashMap<>();
        files.put("spectrum.json", validated.rawBytes());

        Optional<CatalogModels.ImportResult> precheck = checkExistingAnalysis(localAnalysisId, validated.sha256(), files);
        if (precheck.isPresent()) {
            return precheck.get();
        }

        String packageRelpath = "packages/spectrum-v1/" + localAnalysisId;
        CatalogModels.CatalogSession session = new CatalogModels.CatalogSession(
                spectrum.sessionId(),
                spectrum.sourceKind(),
                Optional.empty(),
                Optional.empty(),
                spectrum.centerFrequencyHz(),
                spectrum.sampleRateHz(),
                Optional.empty(),
                Optional.empty(),
                nowUtc,
                nowUtc
        );

        CatalogModels.CatalogAnalysisEntry entry = new CatalogModels.CatalogAnalysisEntry(
                localAnalysisId,
                spectrum.sessionId(),
                spectrum.schemaVersion(),
                CatalogModels.IdentityOrigin.LOCAL_CONTENT_HASH,
                Optional.empty(),
                spectrum.sourceKind(),
                Optional.of(spectrum.sourceKind().contractValue()),
                Optional.empty(),
                Optional.empty(),
                spectrum.hasCandidate() ? ScientificOutcome.CANDIDATE : ScientificOutcome.NO_CANDIDATE,
                Optional.empty(),
                spectrum.sampleRateHz(),
                spectrum.fftSize(),
                spectrum.centerFrequencyHz(),
                FrequencyAxisKind.RELATIVE_BASEBAND_HZ,
                "power_db_relative",
                spectrum.hasCandidate() ? 1 : 0,
                Optional.empty(),
                Optional.empty(),
                nowUtc,
                validated.sha256(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                packageRelpath
        );

        List<CatalogModels.CatalogArtifactRef> artifactRefs = List.of(
                new CatalogModels.CatalogArtifactRef(
                        localAnalysisId,
                        spectrum.sessionId(),
                        "SPECTRUM_V1_JSON",
                        packageRelpath + "/spectrum.json",
                        validated.sha256(),
                        validated.rawBytes().length,
                        "application/json"
                )
        );

        return executeStagedImport("spectrum-v1", session, entry, artifactRefs, files);
    }

    /**
     * Reabre uma análise catalogada verificando primeiro a existência e o SHA-256 de todos os seus
     * artefatos no disco, sem apagar registros do catálogo em caso de indisponibilidade ou adulteração.
     */
    public LoadedDataset openCatalogedAnalysis(String analysisId) {
        CatalogModels.CatalogAnalysisEntry entry = catalogRepository.findAnalysisById(analysisId)
                .orElseThrow(() -> new SpectrumException("Análise não encontrada no catálogo: " + analysisId));

        List<CatalogModels.CatalogArtifactRef> artifacts = catalogRepository.findArtifactsByAnalysisId(analysisId);
        if (artifacts.isEmpty()) {
            throw new SpectrumException("Análise catalogada sem referências de artefatos: " + analysisId);
        }

        // Valida existência, segurança de caminho, tamanho e SHA-256 de cada artefato preservado.
        for (CatalogModels.CatalogArtifactRef ref : artifacts) {
            artifactStore.resolveAndVerifyArtifact(ref);
        }

        Path packageDir = artifactStore.resolvePackageDirectory(entry.packageRelpath());
        if ("analysis/1".equals(entry.contractVersion())) {
            AnalysisPackage pkg = loadAnalysisPackageUseCase.execute(packageDir);
            return new LoadedDataset.AnalysisV1(pkg, packageDir);
        } else {
            Path jsonFile = packageDir.resolve("spectrum.json");
            Spectrum spectrum = loadSpectrumUseCase.execute(jsonFile);
            return new LoadedDataset.SpectrumV1(spectrum, jsonFile);
        }
    }

    public List<CatalogModels.CatalogAnalysisEntry> listCatalogedAnalyses() {
        return catalogRepository.listAllAnalyses();
    }

    public List<CatalogModels.CatalogSession> listCatalogedSessions() {
        return catalogRepository.listAllSessions();
    }

    private CatalogModels.ImportResult executeStagedImport(
            String contractFolder,
            CatalogModels.CatalogSession session,
            CatalogModels.CatalogAnalysisEntry entry,
            List<CatalogModels.CatalogArtifactRef> artifactRefs,
            Map<String, byte[]> filesByRelativeName
    ) {
        ArtifactStore.StagedPackage staged = artifactStore.stageFiles(contractFolder, entry.analysisId(), filesByRelativeName);
        final boolean[] published = {false};
        try {
            catalogRepository.persistImportedAnalysis(session, entry, artifactRefs, () -> {
                staged.publish();
                published[0] = true;
            });
            staged.confirmCommitted();
            return new CatalogModels.ImportResult(
                    CatalogModels.ImportResult.Status.IMPORTED,
                    entry,
                    "Análise '" + entry.analysisId() + "' importada ao catálogo com sucesso."
            );
        } catch (CatalogConflictException concurrentConstraint) {
            if (published[0]) {
                staged.rollbackPublished();
            } else {
                staged.cleanupStaging();
            }
            // Corrida concorrente: consulta o registro vencedor para distinguir reimportação idêntica de conflito real.
            Optional<CatalogModels.ImportResult> resolved = checkExistingAnalysis(
                    entry.analysisId(),
                    entry.contentSha256(),
                    filesByRelativeName
            );
            if (resolved.isPresent()) {
                return resolved.get();
            }
            throw concurrentConstraint;
        } catch (RuntimeException e) {
            if (published[0]) {
                staged.rollbackPublished();
            } else {
                staged.cleanupStaging();
            }
            throw e;
        }
    }

    private Optional<CatalogModels.ImportResult> checkExistingAnalysis(
            String analysisId,
            String contentSha256,
            Map<String, byte[]> incomingFiles
    ) {
        Optional<CatalogModels.CatalogAnalysisEntry> existingOpt = catalogRepository.findAnalysisById(analysisId);
        if (existingOpt.isEmpty()) {
            return Optional.empty();
        }

        CatalogModels.CatalogAnalysisEntry existing = existingOpt.get();
        if (!existing.contentSha256().equals(contentSha256)) {
            throw new CatalogConflictException(
                    "Conflito no catálogo: analysis_id '" + analysisId
                            + "' já existe com conteúdo diferente (SHA-256 divergente). Registro existente preservado."
            );
        }

        List<CatalogModels.CatalogArtifactRef> existingArtifacts = catalogRepository.findArtifactsByAnalysisId(analysisId);
        if (existingArtifacts.size() != incomingFiles.size()) {
            throw new CatalogConflictException(
                    "Conflito no catálogo: analysis_id '" + analysisId
                            + "' já existe com conjunto diferente de artefatos."
            );
        }

        return Optional.of(new CatalogModels.ImportResult(
                CatalogModels.ImportResult.Status.DUPLICATE_IGNORED,
                existing,
                "Análise '" + analysisId + "' já está catalogada com os mesmos hashes (reimportação idempotente)."
        ));
    }

    private static String roleForAnalysisArtifact(String relativeName) {
        return switch (relativeName) {
            case "spectrum.csv" -> "SPECTRUM_CSV";
            case "quality.json" -> "QUALITY_JSON";
            case "candidates.json" -> "CANDIDATES_JSON";
            default -> "EXTRA";
        };
    }
}
