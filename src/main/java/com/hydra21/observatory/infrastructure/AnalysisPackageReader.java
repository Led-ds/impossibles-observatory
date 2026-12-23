package com.hydra21.observatory.infrastructure;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hydra21.observatory.application.AnalysisPackageRepository;
import com.hydra21.observatory.application.CatalogService;
import com.hydra21.observatory.application.LoadAnalysisPackageUseCase;
import com.hydra21.observatory.domain.AnalysisPackage;
import com.hydra21.observatory.domain.AnalysisPackageValidator;
import com.hydra21.observatory.domain.FrequencyAxisKind;
import com.hydra21.observatory.domain.OperationalStatus;
import com.hydra21.observatory.domain.ScientificOutcome;
import com.hydra21.observatory.domain.SourceKind;
import com.hydra21.observatory.domain.SpectrumException;
import com.hydra21.observatory.domain.SpectrumValidationException;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Leitor seguro e verificador de integridade para pacotes científicos {@code analysis/1}.
 *
 * <p>Garante que:
 * <ul>
 *   <li>o diretório e os artefatos não sejam links simbólicos nem escapem da raiz do pacote;</li>
 *   <li>registros operacionais (ex.: {@code .ops}) e arquivos parciais/temporários sejam rejeitados;</li>
 *   <li>os hashes {@code SHA-256} e {@code byte_count} sejam calculados sobre os bytes originais em memória
 *       e o parsing JSON/CSV ocorra exclusivamente sobre esses mesmos bytes validados;</li>
 *   <li>os limites de tamanho de arquivo e número de pontos espectrais sejam respeitados.</li>
 * </ul>
 * </p>
 */
public class AnalysisPackageReader implements AnalysisPackageRepository, CatalogService.RawAnalysisLoader {

    public static final long DEFAULT_MAX_JSON_BYTES = 16L * 1024L * 1024L;
    public static final long DEFAULT_MAX_CSV_BYTES = 64L * 1024L * 1024L;
    public static final int DEFAULT_MAX_SPECTRUM_POINTS = 1_048_576;

    private static final String ARTIFACT_SPECTRUM_CSV = "spectrum.csv";
    private static final String ARTIFACT_QUALITY_JSON = "quality.json";
    private static final String ARTIFACT_CANDIDATES_JSON = "candidates.json";
    private static final Set<String> REQUIRED_ARTIFACTS = Set.of(
            ARTIFACT_SPECTRUM_CSV,
            ARTIFACT_QUALITY_JSON,
            ARTIFACT_CANDIDATES_JSON
    );

    private static final Pattern SAFE_ARTIFACT_NAME = Pattern.compile("^[A-Za-z0-9][A-Za-z0-9._-]{0,254}$");
    private static final Pattern SHA256_PATTERN = Pattern.compile("^[0-9a-f]{64}$");
    private static final List<String> PARTIAL_SUFFIXES = List.of(".tmp", ".part", ".lock", ".staging");

    private final ObjectMapper objectMapper;
    private final long maxJsonBytes;
    private final long maxCsvBytes;
    private final int maxSpectrumPoints;

    public AnalysisPackageReader() {
        this(DEFAULT_MAX_JSON_BYTES, DEFAULT_MAX_CSV_BYTES, DEFAULT_MAX_SPECTRUM_POINTS);
    }

    public AnalysisPackageReader(long maxJsonBytes, long maxCsvBytes, int maxSpectrumPoints) {
        this.objectMapper = createStrictObjectMapper();
        this.maxJsonBytes = maxJsonBytes;
        this.maxCsvBytes = maxCsvBytes;
        this.maxSpectrumPoints = maxSpectrumPoints;
    }

    private static ObjectMapper createStrictObjectMapper() {
        ObjectMapper mapper = new ObjectMapper();
        // Schemas analysis/1, quality/1 e candidates/1 definem additionalProperties: false.
        mapper.configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, true);
        mapper.configure(DeserializationFeature.ACCEPT_FLOAT_AS_INT, false);
        return mapper;
    }

    @Override
    public AnalysisPackage loadFromDirectory(Path packageDirectory) {
        return loadWithRawBytes(packageDirectory).analysisPackage();
    }

    /**
     * Carrega e valida um pacote {@code analysis/1} (aceitando diretório ou caminho para {@code analysis-manifest.json}),
     * devolvendo também o mapa exato de bytes originais validados para preservação no catálogo.
     */
    @Override
    public CatalogService.ValidatedAnalysisBytes loadWithRawBytes(Path selectedPath) {
        if (selectedPath == null || !Files.exists(selectedPath)) {
            throw new SpectrumException("Pacote de análise não encontrado: " + selectedPath);
        }
        if (Files.isSymbolicLink(selectedPath)) {
            throw new SpectrumException("Links simbólicos não são aceitos como pacote de análise: " + selectedPath.getFileName());
        }
        Path packageDirectory = Files.isDirectory(selectedPath)
                ? selectedPath
                : (LoadAnalysisPackageUseCase.MANIFEST_FILE_NAME.equals(selectedPath.getFileName().toString())
                && selectedPath.getParent() != null
                ? selectedPath.getParent()
                : selectedPath);

        validatePackageDirectorySafety(packageDirectory);
        Path realPackageDir = toRealPathChecked(packageDirectory, "diretório do pacote");

        Path manifestPath = realPackageDir.resolve(LoadAnalysisPackageUseCase.MANIFEST_FILE_NAME);
        if (!Files.exists(manifestPath) || !Files.isRegularFile(manifestPath) || Files.isSymbolicLink(manifestPath)) {
            throw new SpectrumException(
                    "Manifesto '" + LoadAnalysisPackageUseCase.MANIFEST_FILE_NAME
                            + "' ausente ou inválido no diretório selecionado."
            );
        }

        byte[] manifestBytes = readFileBounded(manifestPath, maxJsonBytes, LoadAnalysisPackageUseCase.MANIFEST_FILE_NAME);
        String manifestSha256 = sha256Hex(manifestBytes);
        AnalysisManifestDto manifest = parseJson(manifestBytes, AnalysisManifestDto.class, LoadAnalysisPackageUseCase.MANIFEST_FILE_NAME);

        if (manifest == null) {
            throw new SpectrumValidationException("Manifesto analysis-manifest.json está vazio.");
        }
        if (manifest.artifacts() == null || manifest.artifacts().isEmpty()) {
            throw new SpectrumValidationException("Manifesto não declara artefatos.");
        }

        // Verifica segurança de caminhos, tamanho exato e SHA-256 sobre os bytes originais de todos os artefatos.
        Map<String, byte[]> validatedBuffers = new HashMap<>();
        List<AnalysisPackage.ArtifactIntegrity> validatedArtifacts = new ArrayList<>();
        Set<String> seenPaths = new HashSet<>();

        for (AnalysisManifestDto.ArtifactDto artifact : manifest.artifacts()) {
            validateArtifactMetadata(artifact, seenPaths);
            Path resolved = resolveSafeArtifactPath(realPackageDir, artifact.path());
            long limit = artifact.path().endsWith(".csv") ? maxCsvBytes : maxJsonBytes;
            byte[] rawBytes = readFileBounded(resolved, limit, artifact.path());

            if (rawBytes.length != artifact.byteCount()) {
                throw new SpectrumValidationException(
                        "Tamanho divergente no artefato '" + artifact.path() + "': esperado "
                                + artifact.byteCount() + " bytes, encontrado " + rawBytes.length + " bytes."
                );
            }
            String actualSha256 = sha256Hex(rawBytes);
            if (!actualSha256.equals(artifact.sha256())) {
                throw new SpectrumValidationException(
                        "Integridade violada (SHA-256 divergente) no artefato '" + artifact.path() + "'."
                );
            }

            validatedBuffers.put(artifact.path(), rawBytes);
            validatedArtifacts.add(new AnalysisPackage.ArtifactIntegrity(
                    artifact.path(),
                    artifact.mediaType(),
                    actualSha256,
                    rawBytes.length,
                    Optional.ofNullable(artifact.units())
            ));
        }

        for (String required : REQUIRED_ARTIFACTS) {
            if (!validatedBuffers.containsKey(required)) {
                throw new SpectrumValidationException(
                        "Pacote analysis/1 incompleto: artefato obrigatório ausente no manifesto ('" + required + "')."
                );
            }
        }

        // Consome exatamente os bytes já validados por SHA-256 (elimina risco de TOCTOU).
        QualityReportDto qualityDto = parseJson(validatedBuffers.get(ARTIFACT_QUALITY_JSON), QualityReportDto.class, ARTIFACT_QUALITY_JSON);
        CandidatesReportDto candidatesDto = parseJson(validatedBuffers.get(ARTIFACT_CANDIDATES_JSON), CandidatesReportDto.class, ARTIFACT_CANDIDATES_JSON);

        AnalysisPackage analysisPackage = assembleAndValidatePackage(
                manifest,
                manifestSha256,
                qualityDto,
                candidatesDto,
                validatedBuffers.get(ARTIFACT_SPECTRUM_CSV),
                validatedArtifacts
        );

        Map<String, byte[]> allRawFiles = new HashMap<>(validatedBuffers);
        allRawFiles.put(LoadAnalysisPackageUseCase.MANIFEST_FILE_NAME, manifestBytes);
        return new CatalogService.ValidatedAnalysisBytes(analysisPackage, allRawFiles);
    }

    private void validatePackageDirectorySafety(Path packageDirectory) {
        if (packageDirectory == null || !Files.isDirectory(packageDirectory)) {
            throw new SpectrumException("Diretório de pacote analysis/1 inválido.");
        }
        if (Files.isSymbolicLink(packageDirectory)) {
            throw new SpectrumException("Diretório do pacote não pode ser um link simbólico.");
        }
        // Recusa explicitamente diretórios operacionais (.ops) ou nomes parciais/temporários.
        Path normalized = packageDirectory.toAbsolutePath().normalize();
        for (Path part : normalized) {
            String name = part.toString();
            if (".ops".equals(name)) {
                throw new SpectrumValidationException(
                        "Diretórios operacionais ('.ops') não podem ser importados como pacotes científicos concluídos."
                );
            }
        }
        String dirName = normalized.getFileName() != null ? normalized.getFileName().toString() : "";
        for (String suffix : PARTIAL_SUFFIXES) {
            if (dirName.endsWith(suffix)) {
                throw new SpectrumValidationException(
                        "Diretório com sufixo parcial/temporário não é um pacote concluído: '" + dirName + "'."
                );
            }
        }
    }

    private void validateArtifactMetadata(AnalysisManifestDto.ArtifactDto artifact, Set<String> seenPaths) {
        if (artifact == null || artifact.path() == null || artifact.path().isBlank()) {
            throw new SpectrumValidationException("Entrada de artefato sem campo 'path' no manifesto.");
        }
        String path = artifact.path();
        if (LoadAnalysisPackageUseCase.MANIFEST_FILE_NAME.equals(path)) {
            throw new SpectrumValidationException("Manifesto não pode auto-referenciar 'analysis-manifest.json' em artifacts.");
        }
        if (path.contains("..") || path.contains("/") || path.contains("\\") || !SAFE_ARTIFACT_NAME.matcher(path).matches()) {
            throw new SpectrumValidationException("Caminho de artefato inseguro ou inválido no manifesto: '" + path + "'.");
        }
        for (String suffix : PARTIAL_SUFFIXES) {
            if (path.endsWith(suffix)) {
                throw new SpectrumValidationException("Artefato parcial/temporário não permitido no pacote: '" + path + "'.");
            }
        }
        if (!seenPaths.add(path)) {
            throw new SpectrumValidationException("Artefato duplicado no manifesto: '" + path + "'.");
        }
        if (artifact.sha256() == null || !SHA256_PATTERN.matcher(artifact.sha256()).matches()) {
            throw new SpectrumValidationException("SHA-256 inválido declarado para o artefato '" + path + "'.");
        }
        if (artifact.byteCount() == null || artifact.byteCount() < 1) {
            throw new SpectrumValidationException("Campo 'byte_count' inválido para o artefato '" + path + "'.");
        }
        if (artifact.mediaType() == null || artifact.mediaType().isBlank()) {
            throw new SpectrumValidationException("Campo 'media_type' ausente para o artefato '" + path + "'.");
        }
    }

    private Path resolveSafeArtifactPath(Path realPackageDir, String artifactRelativePath) {
        Path candidate = realPackageDir.resolve(artifactRelativePath).normalize();
        if (!candidate.startsWith(realPackageDir)) {
            throw new SpectrumValidationException("Tentativa de path traversal detectada: '" + artifactRelativePath + "'.");
        }
        if (!Files.exists(candidate)) {
            throw new SpectrumValidationException("Artefato referenciado ausente no disco: '" + artifactRelativePath + "'.");
        }
        if (Files.isSymbolicLink(candidate)) {
            throw new SpectrumValidationException("Links simbólicos não são permitidos em artefatos: '" + artifactRelativePath + "'.");
        }
        if (!Files.isRegularFile(candidate)) {
            throw new SpectrumValidationException("Artefato referenciado não é um arquivo regular: '" + artifactRelativePath + "'.");
        }
        Path realArtifact = toRealPathChecked(candidate, artifactRelativePath);
        if (!realArtifact.startsWith(realPackageDir)) {
            throw new SpectrumValidationException("Artefato resolve fora do diretório do pacote: '" + artifactRelativePath + "'.");
        }
        return realArtifact;
    }

    private static Path toRealPathChecked(Path path, String label) {
        try {
            return path.toRealPath();
        } catch (IOException e) {
            throw new SpectrumException("Não foi possível resolver caminho real de '" + label + "': " + e.getMessage(), e);
        }
    }

    private static byte[] readFileBounded(Path filePath, long maxBytes, String label) {
        try {
            long size = Files.size(filePath);
            if (size > maxBytes) {
                throw new SpectrumValidationException(
                        "Arquivo '" + label + "' (" + size + " bytes) excede o limite de leitura (" + maxBytes + " bytes)."
                );
            }
            try (InputStream in = Files.newInputStream(filePath)) {
                byte[] buffer = in.readNBytes((int) maxBytes + 1);
                if (buffer.length > maxBytes) {
                    throw new SpectrumValidationException(
                            "Arquivo '" + label + "' excedeu o limite máximo de " + maxBytes + " bytes durante a leitura."
                    );
                }
                return buffer;
            }
        } catch (IOException e) {
            throw new SpectrumException("Erro ao ler '" + label + "': " + e.getMessage(), e);
        }
    }

    private <T> T parseJson(byte[] rawBytes, Class<T> type, String label) {
        try {
            return objectMapper.readValue(rawBytes, type);
        } catch (JsonProcessingException e) {
            throw new SpectrumException(
                    "JSON inválido em '" + label + "': " + e.getOriginalMessage(),
                    e
            );
        } catch (IOException e) {
            throw new SpectrumException("Erro ao interpretar '" + label + "': " + e.getMessage(), e);
        }
    }

    private AnalysisPackage assembleAndValidatePackage(
            AnalysisManifestDto manifest,
            String manifestSha256,
            QualityReportDto qualityDto,
            CandidatesReportDto candidatesDto,
            byte[] spectrumCsvBytes,
            List<AnalysisPackage.ArtifactIntegrity> validatedArtifacts
    ) {
        OperationalStatus manifestOperational = OperationalStatus.fromContractValue(manifest.operationalStatus());
        ScientificOutcome manifestOutcome = ScientificOutcome.fromContractValue(manifest.scientificOutcome());

        if (manifest.provenance() == null || manifest.provenance().software() == null) {
            throw new SpectrumValidationException("Bloco 'provenance' ou 'provenance.software' ausente no manifesto.");
        }
        if (manifest.parameters() == null || manifest.parameters().fftSize() == null
                || manifest.parameters().sampleRateHz() == null
                || manifest.parameters().searchRegionHz() == null
                || manifest.parameters().searchRegionHz().size() != 2) {
            throw new SpectrumValidationException("Bloco 'parameters' incompleto no manifesto.");
        }
        if (manifest.references() == null || manifest.references().restFrequencyHz() == null) {
            throw new SpectrumValidationException("Bloco 'references' incompleto no manifesto.");
        }
        if (manifest.quality() == null || manifest.quality().scientificallyValid() == null) {
            throw new SpectrumValidationException("Bloco 'quality' incompleto no manifesto.");
        }
        if (manifest.result() == null || manifest.result().candidateCount() == null) {
            throw new SpectrumValidationException("Bloco 'result' incompleto no manifesto.");
        }
        if (qualityDto == null || qualityDto.maskSummary() == null || qualityDto.scientificallyValid() == null) {
            throw new SpectrumValidationException("Arquivo quality.json incompleto.");
        }
        if (candidatesDto == null || candidatesDto.candidates() == null || candidatesDto.candidateCount() == null) {
            throw new SpectrumValidationException("Arquivo candidates.json incompleto.");
        }

        // Consistência cruzada de IDs e estados entre os 3 arquivos JSON.
        if (!manifest.analysisId().equals(qualityDto.analysisId())) {
            throw new SpectrumValidationException("Divergência de 'analysis_id' entre manifesto e quality.json.");
        }
        if (!manifest.analysisId().equals(candidatesDto.analysisId())) {
            throw new SpectrumValidationException("Divergência de 'analysis_id' entre manifesto e candidates.json.");
        }
        if (!AnalysisPackageValidator.SUPPORTED_CANDIDATES_SCHEMA.equals(candidatesDto.schemaVersion())) {
            throw new SpectrumValidationException(
                    "Versão de schema incompatível em candidates.json: '" + candidatesDto.schemaVersion() + "'."
            );
        }
        if (OperationalStatus.fromContractValue(manifest.quality().qualityStatus()) != manifestOperational) {
            throw new SpectrumValidationException("Inconsistência entre 'operational_status' e 'quality.quality_status' no manifesto.");
        }
        if (ScientificOutcome.fromContractValue(manifest.result().scientificOutcome()) != manifestOutcome) {
            throw new SpectrumValidationException("Inconsistência entre 'scientific_outcome' e 'result.scientific_outcome' no manifesto.");
        }
        if (ScientificOutcome.fromContractValue(candidatesDto.scientificOutcome()) != manifestOutcome) {
            throw new SpectrumValidationException("Inconsistência de 'scientific_outcome' entre manifesto e candidates.json.");
        }
        if (!manifest.quality().scientificallyValid().equals(qualityDto.scientificallyValid())) {
            throw new SpectrumValidationException("Inconsistência de 'is_scientifically_valid' entre manifesto e quality.json.");
        }
        if (manifest.result().candidateCount() != candidatesDto.candidateCount()
                || candidatesDto.candidateCount() != candidatesDto.candidates().size()) {
            throw new SpectrumValidationException("Contagem de candidatos inconsistente entre manifesto e candidates.json.");
        }

        List<AnalysisPackage.SpectrumPoint> points = SpectrumCsvParser.parse(
                spectrumCsvBytes,
                manifest.parameters().fftSize(),
                maxSpectrumPoints
        );

        AnalysisPackage.Provenance provenance = new AnalysisPackage.Provenance(
                manifest.provenance().sourceSessionRef(),
                manifest.provenance().inputContractVersion(),
                manifest.provenance().ingestionModality(),
                SourceKind.fromContractValue(manifest.provenance().scientificOrigin()),
                Optional.ofNullable(manifest.provenance().captureManifestSha256()),
                Optional.ofNullable(manifest.provenance().rawDataSha256()),
                Optional.ofNullable(manifest.provenance().rawDataSha512()),
                requireNonNull(manifest.provenance().segmentCount(), "provenance.segment_count"),
                manifest.provenance().software().name(),
                manifest.provenance().software().version(),
                Optional.ofNullable(manifest.provenance().software().gitCommit())
        );

        AnalysisManifestDto.ParametersDto p = manifest.parameters();
        AnalysisPackage.Parameters parameters = new AnalysisPackage.Parameters(
                p.sampleRateHz(),
                p.fftSize(),
                requireNonNull(p.overlapSamples(), "parameters.overlap_samples"),
                requireNonNull(p.stepSamples(), "parameters.step_samples"),
                p.windowName(),
                p.dcPolicy(),
                p.estimatorVersion(),
                p.normalization(),
                p.averaging(),
                p.units(),
                requireNonNull(p.binSpacingHz(), "parameters.bin_spacing_hz"),
                requireNonNull(p.enbwBins(), "parameters.enbw_bins"),
                requireNonNull(p.enbwHz(), "parameters.enbw_hz"),
                requireNonNull(p.samplesProcessed(), "parameters.samples_processed"),
                requireNonNull(p.samplesDiscardedTail(), "parameters.samples_discarded_tail"),
                requireNonNull(p.validWindows(), "parameters.valid_windows"),
                requireNonNull(p.searchRegionHz().get(0), "parameters.search_region_hz[0]"),
                requireNonNull(p.searchRegionHz().get(1), "parameters.search_region_hz[1]"),
                p.detectorVersion(),
                p.configSha256()
        );

        AnalysisPackage.References references = new AnalysisPackage.References(
                Optional.ofNullable(manifest.references().centerFrequencyHz()),
                FrequencyAxisKind.fromContractValue(manifest.references().frequencyAxisKind()),
                manifest.references().frequencyReference(),
                manifest.references().restFrequencyHz(),
                manifest.references().dopplerCorrection()
        );

        List<AnalysisPackage.QualityIssue> issues = qualityDto.issues() == null
                ? List.of()
                : qualityDto.issues().stream()
                .map(i -> new AnalysisPackage.QualityIssue(i.code(), i.severity(), i.message()))
                .toList();

        QualityReportDto.MaskSummaryDto mask = qualityDto.maskSummary();
        AnalysisPackage.Quality quality = new AnalysisPackage.Quality(
                qualityDto.schemaVersion(),
                qualityDto.scientificallyValid(),
                OperationalStatus.fromContractValue(qualityDto.operationalStatus()),
                ScientificOutcome.fromContractValue(qualityDto.scientificOutcome()),
                requireNonNull(mask.totalBins(), "mask_summary.total_bins"),
                requireNonNull(mask.unmaskedBins(), "mask_summary.unmasked_bins"),
                requireNonNull(mask.maskedBins(), "mask_summary.masked_bins"),
                requireNonNull(mask.maskDc(), "mask_summary.mask_dc"),
                requireNonNull(mask.dcMaskHalfWidthHz(), "mask_summary.dc_mask_half_width_hz"),
                requireNonNull(manifest.quality().effectiveSegments(), "quality.effective_segments"),
                requireNonNull(manifest.quality().excludedSegments(), "quality.excluded_segments"),
                issues,
                qualityDto.metadataLimitations(),
                qualityDto.inconclusiveReasons()
        );

        List<AnalysisPackage.Candidate> candidates = candidatesDto.candidates().stream()
                .map(c -> new AnalysisPackage.Candidate(
                        c.candidateId(),
                        c.featureClass(),
                        requireNonNull(c.centerOffsetHz(), "candidate.center_offset_hz"),
                        Optional.ofNullable(c.centerFrequencyHz()),
                        requireNonNull(c.peakOffsetHz(), "candidate.peak_offset_hz"),
                        c.centerEstimator(),
                        Optional.ofNullable(c.widthHz()),
                        c.widthDefinition(),
                        requireNonNull(c.numBins(), "candidate.num_bins"),
                        requireNonNull(c.detectionMetric(), "candidate.detection_metric"),
                        c.metricUnit(),
                        requireNonNull(c.peakZScore(), "candidate.peak_z_score"),
                        requireNonNull(c.integratedZScore(), "candidate.integrated_z_score"),
                        requireNonNull(c.peakExcessDb(), "candidate.peak_excess_db"),
                        requireNonNull(c.startOffsetHz(), "candidate.start_offset_hz"),
                        requireNonNull(c.endOffsetHz(), "candidate.end_offset_hz"),
                        c.flags()
                ))
                .toList();

        return new AnalysisPackage(
                manifest.schemaVersion(),
                manifest.analysisId(),
                manifest.sessionId(),
                manifestOperational,
                manifestOutcome,
                manifest.createdAtUtc(),
                manifest.completedAtUtc(),
                manifestSha256,
                provenance,
                parameters,
                references,
                quality,
                candidates,
                points,
                validatedArtifacts,
                manifest.limitations()
        );
    }

    private static <T> T requireNonNull(T value, String fieldName) {
        if (value == null) {
            throw new SpectrumValidationException("Campo obrigatório ausente: '" + fieldName + "'.");
        }
        return value;
    }

    private static String sha256Hex(byte[] bytes) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("Algoritmo SHA-256 indisponível na JVM.", e);
        }
    }
}
