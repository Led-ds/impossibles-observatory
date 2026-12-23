package com.hydra21.observatory.application;

import com.hydra21.observatory.domain.AnalysisPackage;
import com.hydra21.observatory.domain.SpectrumException;
import com.hydra21.observatory.infrastructure.AnalysisPackageReader;
import com.hydra21.observatory.infrastructure.AnalysisPackageTestSupport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class LoadAnalysisPackageUseCaseTest {

    private final LoadAnalysisPackageUseCase useCase = new LoadAnalysisPackageUseCase(new AnalysisPackageReader());

    @Test
    void shouldLoadFromPackageDirectoryAndFromManifestPath(@TempDir Path tempDir) throws IOException {
        Path pkgDir = AnalysisPackageTestSupport.writeValidPackage(
                tempDir.resolve("pkg-ok"),
                "demo-uc-001",
                "OK",
                "NO_CANDIDATE",
                true,
                false,
                false
        );

        AnalysisPackage fromDir = useCase.execute(pkgDir);
        AnalysisPackage fromManifest = useCase.execute(pkgDir.resolve("analysis-manifest.json"));

        assertEquals("demo-uc-001", fromDir.analysisId());
        assertEquals("demo-uc-001", fromManifest.analysisId());
    }

    @Test
    void shouldRejectNullMissingAndSymlinkPaths(@TempDir Path tempDir) throws IOException {
        assertThrows(SpectrumException.class, () -> useCase.execute(null));
        assertThrows(SpectrumException.class, () -> useCase.execute(tempDir.resolve("nao-existe")));

        Path realDir = AnalysisPackageTestSupport.writeValidPackage(
                tempDir.resolve("real-pkg"),
                "demo-uc-002",
                "OK",
                "NO_CANDIDATE",
                true,
                false,
                false
        );
        Path symlinkDir = tempDir.resolve("link-pkg");
        Files.createSymbolicLink(symlinkDir, realDir);

        assertThrows(SpectrumException.class, () -> useCase.execute(symlinkDir));
    }
}
