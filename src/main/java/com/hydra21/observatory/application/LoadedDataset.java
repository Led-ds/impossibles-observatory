package com.hydra21.observatory.application;

import com.hydra21.observatory.domain.AnalysisPackage;
import com.hydra21.observatory.domain.Spectrum;

import java.nio.file.Path;
import java.util.Objects;

/**
 * Representação discriminada de um conjunto de dados carregado na sessão de visualização,
 * suportando tanto o contrato legado {@code spectrum/v1} quanto o pacote científico {@code analysis/1}.
 */
public sealed interface LoadedDataset permits LoadedDataset.SpectrumV1, LoadedDataset.AnalysisV1 {

    Path sourcePath();

    record SpectrumV1(Spectrum spectrum, Path sourcePath) implements LoadedDataset {
        public SpectrumV1 {
            Objects.requireNonNull(spectrum, "spectrum não pode ser nulo");
            Objects.requireNonNull(sourcePath, "sourcePath não pode ser nulo");
        }
    }

    record AnalysisV1(AnalysisPackage analysisPackage, Path sourcePath) implements LoadedDataset {
        public AnalysisV1 {
            Objects.requireNonNull(analysisPackage, "analysisPackage não pode ser nulo");
            Objects.requireNonNull(sourcePath, "sourcePath não pode ser nulo");
        }
    }
}
