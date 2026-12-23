package com.hydra21.observatory.infrastructure;

import com.hydra21.observatory.application.ProcessRunnerPort;
import com.hydra21.observatory.domain.OrchestrationModels;
import com.hydra21.observatory.domain.SpectrumException;

import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Adaptador de execução local baseado em {@link ProcessBuilder} com argumentos separados (sem shell).
 *
 * <p>Drena {@code stdout} e {@code stderr} em threads daemon separadas para eliminar risco de
 * deadlock em saídas volumosas, aplica limite de bytes gravados no arquivo de log, controla
 * timeout configurável e suporta cancelamento cooperativo ({@code SIGTERM} via {@code destroy()},
 * escalando para {@code destroyForcibly()} após o prazo de graça).</p>
 */
public class LocalProcessAdapter implements ProcessRunnerPort {

    private static final int TAIL_BUFFER_CHARS = 8192;

    @Override
    public RunningProcess start(OrchestrationModels.ProcessExecutionSpec spec) {
        if (spec == null || spec.command().isEmpty()) {
            throw new SpectrumException("Comando de execução externo não pode ser vazio.");
        }
        try {
            if (spec.workingDirectory() != null) {
                Files.createDirectories(spec.workingDirectory());
            }
            if (spec.logFile() != null && spec.logFile().getParent() != null) {
                Files.createDirectories(spec.logFile().getParent());
            }

            ProcessBuilder pb = new ProcessBuilder(spec.command());
            if (spec.workingDirectory() != null) {
                pb.directory(spec.workingDirectory().toFile());
            }
            pb.redirectErrorStream(false);

            Process process = pb.start();
            Optional<Long> pid = Optional.of(process.pid());
            Optional<String> startInstant = process.toHandle().info().startInstant().map(Instant::toString);

            return new LocalRunningProcess(process, spec, pid, startInstant);
        } catch (IOException e) {
            throw new SpectrumException("Falha ao iniciar processo externo: " + e.getMessage(), e);
        }
    }

    private static final class LocalRunningProcess implements RunningProcess {
        private final Process process;
        private final OrchestrationModels.ProcessExecutionSpec spec;
        private final Optional<Long> pid;
        private final Optional<String> startInstantUtc;
        private final AtomicBoolean cancelled = new AtomicBoolean(false);
        private final AtomicLong totalBytesWritten = new AtomicLong(0L);
        private final AtomicBoolean logTruncatedNoted = new AtomicBoolean(false);
        private final Object logWriteLock = new Object();
        private final StringBuilder stdoutTail = new StringBuilder();
        private final StringBuilder stderrTail = new StringBuilder();
        private final OutputStream logOut;
        private final Thread stdoutDrainer;
        private final Thread stderrDrainer;

        private LocalRunningProcess(
                Process process,
                OrchestrationModels.ProcessExecutionSpec spec,
                Optional<Long> pid,
                Optional<String> startInstantUtc
        ) throws IOException {
            this.process = process;
            this.spec = spec;
            this.pid = pid;
            this.startInstantUtc = startInstantUtc;
            this.logOut = new BufferedOutputStream(Files.newOutputStream(
                    spec.logFile(),
                    StandardOpenOption.CREATE,
                    StandardOpenOption.TRUNCATE_EXISTING,
                    StandardOpenOption.WRITE
            ));

            this.stdoutDrainer = startDrainer("proc-stdout-" + process.pid(), process.getInputStream(), "[STDOUT] ", stdoutTail);
            this.stderrDrainer = startDrainer("proc-stderr-" + process.pid(), process.getErrorStream(), "[STDERR] ", stderrTail);
        }

        private Thread startDrainer(String name, InputStream stream, String prefix, StringBuilder tailBuf) {
            Thread thread = new Thread(() -> drainStream(stream, prefix, tailBuf), name);
            thread.setDaemon(true);
            thread.start();
            return thread;
        }

        private void drainStream(InputStream stream, String prefix, StringBuilder tailBuf) {
            byte[] buf = new byte[8192];
            try (InputStream in = stream) {
                int read;
                while ((read = in.read(buf)) != -1) {
                    String chunk = new String(buf, 0, read, StandardCharsets.UTF_8);
                    appendTail(tailBuf, chunk);
                    writeBoundedLog(prefix, buf, read);
                }
            } catch (IOException ignored) {
                // Stream fechado ao encerrar o processo.
            }
        }

        private void appendTail(StringBuilder tailBuf, String chunk) {
            synchronized (tailBuf) {
                tailBuf.append(chunk);
                if (tailBuf.length() > TAIL_BUFFER_CHARS) {
                    tailBuf.delete(0, tailBuf.length() - TAIL_BUFFER_CHARS);
                }
            }
        }

        private void writeBoundedLog(String prefix, byte[] data, int length) {
            long maxBytes = spec.maxLogBytes() > 0 ? spec.maxLogBytes() : 2L * 1024L * 1024L;
            synchronized (logWriteLock) {
                try {
                    long current = totalBytesWritten.get();
                    if (current >= maxBytes) {
                        if (logTruncatedNoted.compareAndSet(false, true)) {
                            byte[] notice = "\n[LOG TRUNCADO: limite máximo atingido]\n".getBytes(StandardCharsets.UTF_8);
                            logOut.write(notice);
                            logOut.flush();
                        }
                        return;
                    }
                    int allowed = (int) Math.min(length, maxBytes - current);
                    if (allowed > 0) {
                        logOut.write(data, 0, allowed);
                        totalBytesWritten.addAndGet(allowed);
                    }
                } catch (IOException ignored) {
                    // Melhor esforço para não interromper drenagem do processo.
                }
            }
        }

        @Override
        public Optional<Long> pid() {
            return pid;
        }

        @Override
        public Optional<String> startInstantUtc() {
            return startInstantUtc;
        }

        @Override
        public void cancelCooperatively(Duration gracePeriod) {
            cancelled.set(true);
            if (!process.isAlive()) {
                return;
            }
            // Envia SIGTERM cooperativo (aceito por Herculoids-Capture e SpaceGhost-Spectrum).
            process.destroy();
            try {
                long graceMs = gracePeriod == null ? 3000L : Math.max(200L, gracePeriod.toMillis());
                if (!process.waitFor(graceMs, TimeUnit.MILLISECONDS) && process.isAlive()) {
                    process.destroyForcibly();
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                if (process.isAlive()) {
                    process.destroyForcibly();
                }
            }
        }

        @Override
        public OrchestrationModels.ProcessExecutionResult awaitCompletion() {
            boolean timedOut = false;
            int exitCode = -1;
            try {
                long timeoutMs = spec.timeout() == null ? 120_000L : Math.max(100L, spec.timeout().toMillis());
                boolean finished = process.waitFor(timeoutMs, TimeUnit.MILLISECONDS);
                if (!finished) {
                    timedOut = true;
                    process.destroy();
                    if (!process.waitFor(2000, TimeUnit.MILLISECONDS) && process.isAlive()) {
                        process.destroyForcibly();
                        process.waitFor(2000, TimeUnit.MILLISECONDS);
                    }
                }
                exitCode = process.isAlive() ? -1 : process.exitValue();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                cancelled.set(true);
                if (process.isAlive()) {
                    process.destroyForcibly();
                }
            } finally {
                joinQuietly(stdoutDrainer);
                joinQuietly(stderrDrainer);
                synchronized (logWriteLock) {
                    try {
                        logOut.flush();
                        logOut.close();
                    } catch (IOException ignored) {
                        // Melhor esforço.
                    }
                }
            }

            String outTail;
            synchronized (stdoutTail) {
                outTail = stdoutTail.toString();
            }
            String errTail;
            synchronized (stderrTail) {
                errTail = stderrTail.toString();
            }

            return new OrchestrationModels.ProcessExecutionResult(
                    exitCode,
                    timedOut,
                    cancelled.get(),
                    pid,
                    startInstantUtc,
                    outTail,
                    errTail,
                    spec.logFile()
            );
        }

        private static void joinQuietly(Thread t) {
            try {
                t.join(3000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }
}
