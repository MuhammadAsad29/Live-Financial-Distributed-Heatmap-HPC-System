package com.financialhpc.concurrent;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.OptionalInt;
import java.util.concurrent.TimeUnit;

public final class HyperThreadDetector {
    private HyperThreadDetector() {
    }

    public static int logicalProcessorCount() {
        return Runtime.getRuntime().availableProcessors();
    }

    public static OptionalInt physicalCoreCount() {
        if (!System.getProperty("os.name", "").toLowerCase().contains("windows")) {
            return OptionalInt.empty();
        }

        Process process = null;
        try {
            process = new ProcessBuilder(
                    "powershell.exe",
                    "-NoProfile",
                    "-NonInteractive",
                    "-Command",
                    "(Get-CimInstance Win32_Processor | Measure-Object -Property NumberOfCores -Sum).Sum")
                    .redirectErrorStream(true)
                    .start();
            if (!process.waitFor(Duration.ofSeconds(2).toMillis(), TimeUnit.MILLISECONDS)) {
                process.destroyForcibly();
                return OptionalInt.empty();
            }
            String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim();
            int cores = Integer.parseInt(output);
            return cores > 0 ? OptionalInt.of(cores) : OptionalInt.empty();
        } catch (IOException | InterruptedException | NumberFormatException exception) {
            if (exception instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            if (process != null) {
                process.destroyForcibly();
            }
            return OptionalInt.empty();
        }
    }
}
