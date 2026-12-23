package com.hydra21.observatory.infrastructure;

import com.hydra21.observatory.application.ArtifactStore;
import com.hydra21.observatory.domain.CatalogConflictException;
import com.hydra21.observatory.domain.CatalogIntegrityException;
import com.hydra21.observatory.domain.CatalogModels;
import com.hydra21.observatory.domain.SpectrumException;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Repositório físico local de artefatos científicos preservados pelo catálogo.
 *
 * <p>Garante preservação bit a bit dos bytes validados, staging isolado com marcador explícito
 * de propriedade ({@value #STAGING_OWNER_MARKER}), publicação sem sobrescrita, proteção contra
 * path traversal/symlinks e reconciliação segura na inicialização.</p>
 */
public class LocalArtifactStore implements ArtifactStore {

    public static final String STAGING_OWNER_MARKER = ".observatory-staging-owner";
    private static final Pattern SAFE_SEGMENT = Pattern.compile("^[A-Za-z0-9][A-Za-z0-9._-]{0,127}$");

    private final Path artifactsRoot;
    private final Path packagesRoot;
    private final Path stagingRoot;

    public LocalArtifactStore(Path artifactsRoot) {
        this.artifactsRoot = Objects.requireNonNull(artifactsRoot, "artifactsRoot não pode ser nulo")
                .toAbsolutePath()
                .normalize();
        this.packagesRoot = this.artifactsRoot.resolve("packages");
        this.stagingRoot = this.artifactsRoot.resolve(".staging");
    }

    @Override
    public StagedPackage stageFiles(String contractFolder, String analysisId, Map<String, byte[]> filesByRelativeName) {
        validateSafeSegment(contractFolder, "contractFolder");
        validateSafeSegment(analysisId, "analysisId");
        ensureDirectories();

        String txId = "tx-" + UUID.randomUUID();
        Path txStagingRoot = stagingRoot.resolve(txId);
        Path payloadDir = txStagingRoot.resolve("payload");
        Path finalParentDir = packagesRoot.resolve(contractFolder);
        Path finalTargetDir = finalParentDir.resolve(analysisId);
        String finalRelpath = "packages/" + contractFolder + "/" + analysisId;

        try {
            Files.createDirectories(payloadDir);
            Files.createDirectories(finalParentDir);

            // Marcador explícito que comprova propriedade da aplicação para limpeza segura na reconciliação.
            Files.writeString(
                    txStagingRoot.resolve(STAGING_OWNER_MARKER),
                    "owner=impossibles-observatory\ntx_id=" + txId + "\nanalysis_id=" + analysisId
                            + "\ncreated_at_utc=" + Instant.now() + "\n",
                    StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE_NEW,
                    StandardOpenOption.WRITE
            );

            for (Map.Entry<String, byte[]> fileEntry : filesByRelativeName.entrySet()) {
                String fileName = fileEntry.getKey();
                validateSafeSegment(fileName, "nome de artefato");
                Path dest = payloadDir.resolve(fileName).normalize();
                if (!dest.startsWith(payloadDir)) {
                    throw new SpectrumException("Caminho de artefato escapa do staging: " + fileName);
                }
                Files.write(dest, fileEntry.getValue(), StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
            }
        } catch (IOException e) {
            deleteDirectoryQuietly(txStagingRoot);
            throw new SpectrumException("Falha ao gravar artefatos em staging local: " + e.getMessage(), e);
        }

        return new LocalStagedPackage(txStagingRoot, payloadDir, finalTargetDir, finalRelpath);
    }

    @Override
    public Path resolveAndVerifyArtifact(CatalogModels.CatalogArtifactRef artifactRef) {
        Path resolved = resolveSafeInsideArtifacts(artifactRef.relativePath());
        if (!Files.exists(resolved)) {
            throw new CatalogIntegrityException(
                    "Artefato catalogado ausente no disco ('" + artifactRef.relativePath()
                            + "'). O registro do catálogo foi preservado."
            );
        }
        if (Files.isSymbolicLink(resolved) || !Files.isRegularFile(resolved)) {
            throw new CatalogIntegrityException(
                    "Artefato catalogado inválido ou link simbólico inseguro: '" + artifactRef.relativePath() + "'."
            );
        }

        try {
            Path realArtifactsRoot = artifactsRoot.toRealPath();
            Path realArtifact = resolved.toRealPath();
            if (!realArtifact.startsWith(realArtifactsRoot)) {
                throw new CatalogIntegrityException(
                        "Artefato resolve fora do diretório do catálogo: '" + artifactRef.relativePath() + "'."
                );
            }

            byte[] bytes = Files.readAllBytes(realArtifact);
            if (bytes.length != artifactRef.byteCount()) {
                throw new CatalogIntegrityException(
                        "Artefato adulterado (tamanho divergente) em '" + artifactRef.relativePath()
                                + "': esperado " + artifactRef.byteCount() + " bytes, encontrado " + bytes.length + "."
                );
            }
            String actualSha256 = sha256Hex(bytes);
            if (!actualSha256.equals(artifactRef.sha256())) {
                throw new CatalogIntegrityException(
                        "Artefato adulterado (SHA-256 divergente) em '" + artifactRef.relativePath()
                                + "'. O registro do catálogo foi preservado."
                );
            }
            return realArtifact;
        } catch (IOException e) {
            throw new CatalogIntegrityException(
                    "Erro ao verificar integridade do artefato '" + artifactRef.relativePath() + "': " + e.getMessage(),
                    e
            );
        }
    }

    @Override
    public Path resolvePackageDirectory(String packageRelpath) {
        Path resolved = resolveSafeInsideArtifacts(packageRelpath);
        if (!Files.exists(resolved) || !Files.isDirectory(resolved) || Files.isSymbolicLink(resolved)) {
            throw new CatalogIntegrityException(
                    "Diretório de pacote catalogado indisponível ou inválido: '" + packageRelpath + "'."
            );
        }
        try {
            Path realRoot = artifactsRoot.toRealPath();
            Path realDir = resolved.toRealPath();
            if (!realDir.startsWith(realRoot)) {
                throw new CatalogIntegrityException("Diretório de pacote resolve fora do repositório local.");
            }
            return realDir;
        } catch (IOException e) {
            throw new CatalogIntegrityException("Falha ao resolver diretório do pacote: " + e.getMessage(), e);
        }
    }

    @Override
    public CatalogModels.RecoveryReport reconcileInterruptedStaging() {
        if (!Files.exists(stagingRoot) || !Files.isDirectory(stagingRoot)) {
            return new CatalogModels.RecoveryReport(0, 0, List.of());
        }

        int cleaned = 0;
        List<String> skipped = new ArrayList<>();
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(stagingRoot)) {
            for (Path entry : stream) {
                if (Files.isSymbolicLink(entry)) {
                    skipped.add(entry.getFileName().toString() + " (symlink ignorado)");
                    continue;
                }
                Path ownerMarker = entry.resolve(STAGING_OWNER_MARKER);
                if (Files.isDirectory(entry) && Files.isRegularFile(ownerMarker) && !Files.isSymbolicLink(ownerMarker)) {
                    deleteDirectoryQuietly(entry);
                    cleaned++;
                } else {
                    // Nunca remove arquivos ou pastas cuja propriedade não pôde ser confirmada.
                    skipped.add(entry.getFileName().toString());
                }
            }
        } catch (IOException e) {
            throw new SpectrumException("Falha ao reconciliar diretório de staging: " + e.getMessage(), e);
        }

        return new CatalogModels.RecoveryReport(0, cleaned, skipped);
    }

    private Path resolveSafeInsideArtifacts(String relativePath) {
        if (relativePath == null || relativePath.isBlank() || relativePath.startsWith("/") || relativePath.contains("..")) {
            throw new CatalogIntegrityException("Caminho relativo inválido no catálogo: '" + relativePath + "'.");
        }
        Path candidate = artifactsRoot.resolve(relativePath).normalize();
        if (!candidate.startsWith(artifactsRoot)) {
            throw new CatalogIntegrityException("Tentativa de path traversal no catálogo: '" + relativePath + "'.");
        }
        return candidate;
    }

    private void ensureDirectories() {
        try {
            Files.createDirectories(packagesRoot);
            Files.createDirectories(stagingRoot);
        } catch (IOException e) {
            throw new SpectrumException("Não foi possível inicializar diretórios do ArtifactStore: " + e.getMessage(), e);
        }
    }

    private static void validateSafeSegment(String segment, String label) {
        if (segment == null || !SAFE_SEGMENT.matcher(segment).matches()) {
            throw new SpectrumException("Segmento de caminho inseguro em " + label + ": '" + segment + "'.");
        }
    }

    private static void deleteDirectoryQuietly(Path dir) {
        if (dir == null || !Files.exists(dir)) {
            return;
        }
        try (Stream<Path> walk = Files.walk(dir)) {
            walk.sorted(Comparator.reverseOrder()).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException ignored) {
                    // Melhor esforço em limpeza de staging/rollback.
                }
            });
        } catch (IOException ignored) {
            // Melhor esforço.
        }
    }

    private static String sha256Hex(byte[] bytes) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("Algoritmo SHA-256 indisponível na JVM.", e);
        }
    }

    private static final class LocalStagedPackage implements StagedPackage {
        private final Path txStagingRoot;
        private final Path payloadDir;
        private final Path finalTargetDir;
        private final String finalRelpath;

        private LocalStagedPackage(Path txStagingRoot, Path payloadDir, Path finalTargetDir, String finalRelpath) {
            this.txStagingRoot = txStagingRoot;
            this.payloadDir = payloadDir;
            this.finalTargetDir = finalTargetDir;
            this.finalRelpath = finalRelpath;
        }

        @Override
        public String finalPackageRelpath() {
            return finalRelpath;
        }

        @Override
        public void publish() {
            if (Files.exists(finalTargetDir)) {
                throw new CatalogConflictException(
                        "Destino de artefatos já existe e não será sobrescrito: " + finalRelpath
                );
            }
            try {
                try {
                    Files.move(payloadDir, finalTargetDir, StandardCopyOption.ATOMIC_MOVE);
                } catch (AtomicMoveNotSupportedException fallback) {
                    Files.move(payloadDir, finalTargetDir);
                }
                deleteDirectoryQuietly(txStagingRoot);
            } catch (IOException e) {
                throw new SpectrumException("Falha ao publicar artefatos no repositório local: " + e.getMessage(), e);
            }
        }

        @Override
        public void cleanupStaging() {
            deleteDirectoryQuietly(txStagingRoot);
        }

        @Override
        public void rollbackPublished() {
            deleteDirectoryQuietly(finalTargetDir);
            deleteDirectoryQuietly(txStagingRoot);
        }
    }
}
