package com.example.preprocess.service;

import com.example.preprocess.config.AppProperties;
import com.example.preprocess.dto.Options;
import com.example.preprocess.dto.PreprocessResult;
import com.example.preprocess.exception.InvalidPdfException;
import com.example.preprocess.exception.ServiceBusyException;
import com.example.preprocess.exception.StorageException;
import com.example.preprocess.service.pdf.PdfRenderer;
import com.example.preprocess.service.pdf.PdfSession;
import com.example.preprocess.service.pdf.RenderedPage;
import org.springframework.stereotype.Service;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Semaphore;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

@Service
public class PreprocessService {
    private final PdfRenderer renderer;
    private final int maxPages;
    private final Semaphore slots;
    public PreprocessService(PdfRenderer renderer, AppProperties props) {
        this.renderer = renderer;
        this.maxPages = props.maxPages();
        this.slots = new Semaphore(props.maxParallel());
    }
    public PreprocessResult preprocess(Path input, Options options) {
        if (!slots.tryAcquire()) {
            throw new ServiceBusyException("Server is busy, please retry shortly");
        }
        try (PdfSession session = renderer.open(input)) {
            return write(session, options);
        }
        catch (IOException e) {
            throw new StorageException("Result could not be written", e);
        }
        finally {
            slots.release();
        }
    }
    private PreprocessResult write(PdfSession session, Options options) throws IOException {
        int count = session.pageCount();
        if (count == 0 || count > maxPages) {
            throw new InvalidPdfException("Document must have 1 to " + maxPages + " pages");
        }
        boolean zip = count > 1;
        List<Integer> blurred = new ArrayList<>();
        Path out = Files.createTempFile("result-", zip ? ".zip" : ".png");
        boolean done = false;
        try (OutputStream stream = Files.newOutputStream(out)) {
            if (zip) {
                try (ZipOutputStream zipped = new ZipOutputStream(stream)) {
                    for (int i = 0; i < count; i++) {
                        zipped.putNextEntry(new ZipEntry("page-%03d.png".formatted(i + 1)));
                        zipped.write(render(session, i, options, blurred));
                        zipped.closeEntry();
                    }
                }
            }
            else {
                stream.write(render(session, 0, options, blurred));
            }
            done = true;
            return new PreprocessResult(out, zip, count, blurred);
        }
        finally {
            if (!done) {
                Files.deleteIfExists(out);
            }
        }
    }
    private static byte[] render(PdfSession session, int index, Options options, List<Integer> blurred) {
        RenderedPage page = session.render(index, options);
        if (page.blurred()) {
            blurred.add(index + 1);
        }
        return page.png();
    }
}