package com.example.preprocess.service.pdf;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import com.example.preprocess.exception.InvalidPdfException;
import com.example.preprocess.exception.ServiceBusyException;
import com.example.preprocess.exception.StorageException;
import com.example.preprocess.util.IoUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

final class OfficeConverter {
    private static final Logger log = LoggerFactory.getLogger(OfficeConverter.class);
    private final String soffice;
    private final long timeoutSeconds;
    OfficeConverter(String soffice, long timeoutSeconds) {
        this.soffice = soffice;
        this.timeoutSeconds = timeoutSeconds;
    }
    record Converted(Path pdf, Path workDir) {
    }
    Converted toPdf(Path source, String extension) {
        Path dir = null;
        boolean done = false;
        Process process = null;
        try {
            dir = Files.createTempDirectory("convert-");
            Path input = Files.copy(source, dir.resolve("input." + extension), StandardCopyOption.REPLACE_EXISTING);
            List<String> command = new ArrayList<>(List.of(soffice, "-env:UserInstallation=" + dir.resolve("profile").toUri(), "--headless", "--norestore", "--nolockcheck"));
            command.addAll(List.of("--convert-to", "pdf", "--outdir", dir.toString(), input.toString()));
            Path output = dir.resolve("soffice.log");
            process = new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(output.toFile()).start();
            if (!process.waitFor(timeoutSeconds, TimeUnit.SECONDS)) {
                throw new InvalidPdfException("Document took too long to convert");
            }
            Path pdf = dir.resolve("input.pdf");
            if (process.exitValue() != 0 || !Files.isRegularFile(pdf)) {
                log.warn("Conversion of .{} failed (exit {})", extension, process.exitValue());
                throw new InvalidPdfException("Document could not be converted. It may be damaged or password protected");
            }
            done = true;
            return new Converted(pdf, dir);
        }
        catch (IOException e) {
            throw new StorageException("Document conversion is not available. Check that LibreOffice is installed (app.soffice-path)", e);
        }
        catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ServiceBusyException("Document conversion was interrupted, please retry");
        }
        finally {
            if (process != null && process.isAlive()) {
                kill(process);
            }
            if (!done) {
                IoUtils.deleteTree(dir, log);
            }
        }
    }
    private static void kill(Process process) {
        process.descendants().forEach(ProcessHandle::destroyForcibly);
        process.destroyForcibly();
        process.onExit().completeOnTimeout(process, 5, TimeUnit.SECONDS).join();
    }
}