package com.example.preprocess.service.pdf;

import java.util.LinkedHashMap;
import java.util.Map;
import com.example.preprocess.config.AppProperties;
import com.example.preprocess.dto.Options;
import com.example.preprocess.exception.ApiException;
import com.example.preprocess.exception.InvalidPdfException;
import com.example.preprocess.util.IoUtils;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.opencv.core.*;
import org.opencv.imgcodecs.Imgcodecs;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Iterator;

@Component
public class PdfBoxRenderer implements PdfRenderer {
    private static final Logger log = LoggerFactory.getLogger(PdfBoxRenderer.class);
    private static final long MAX_SOURCE_PIXELS = 60_000_000L;
    static {
        nu.pattern.OpenCV.loadLocally();
        ImageIO.scanForPlugins();
    }
    private final int dpi;
    private final int maxSide;
    private final OfficeConverter converter;
    private final BlurLimits blurLimits;
    public PdfBoxRenderer(AppProperties props) {
        this.dpi = props.dpi();
        this.maxSide = props.maxSide();
        this.blurLimits = new BlurLimits(props.blurMild(), props.blurSevere());
        this.converter = new OfficeConverter(props.sofficePath(), props.convertTimeoutSeconds());
    }
    @Override
    public PdfSession open(Path file) {
        FileTypes.FileType type = FileTypes.detect(file);
        try {
            return switch (type.kind()) {
                case PDF -> new Session(Loader.loadPDF(file.toFile()), null);
                case IMAGE -> new ImageSession(file);
                case OFFICE -> openOffice(file, type.extension());
            };
        }
        catch (InvalidPasswordException e) {
            throw new InvalidPdfException("Document is password protected", e);
        }
        catch (ApiException e) {
            throw e;
        }
        catch (IOException | RuntimeException e) {
            throw new InvalidPdfException("Document is unreadable", e);
        }
    }
    private PdfSession openOffice(Path file, String extension) throws IOException {
        OfficeConverter.Converted converted = converter.toPdf(file, extension);
        boolean opened = false;
        try {
            PdfSession session = new Session(Loader.loadPDF(converted.pdf().toFile()), converted.workDir());
            opened = true;
            return session;
        }
        finally {
            if (!opened) {
                IoUtils.deleteTree(converted.workDir(), log);
            }
        }
    }
    private final class Session implements PdfSession {
        private final PDDocument document;
        private final PDFRenderer renderer;
        private final Path workDir;
        Session(PDDocument document, Path workDir) {
            this.document = document;
            this.renderer = new PDFRenderer(document);
            this.workDir = workDir;
        }
        @Override
        public int pageCount() {
            return document.getNumberOfPages();
        }
        @Override
        public RenderedPage render(int index, Options options) {
            var box = document.getPage(index).getCropBox();
            float longest = Math.max(box.getWidth(), box.getHeight());
            if (longest <= 0) {
                throw new InvalidPdfException("Page has no size");
            }
            long started = System.nanoTime();
            try {
                BufferedImage page = renderer.renderImage(index, Math.min(dpi / 72f, maxSide / longest), ImageType.RGB);
                Map<String, String> report = new LinkedHashMap<>();
                Processed result = ImagePipeline.process(page, false, options, blurLimits, report);
                logPage(index, page, result.image(), report, started);
                return new RenderedPage(png(result.image()), result.blurred());
            }
            catch (ApiException e) {
                throw e;
            }
            catch (IOException | RuntimeException e) {
                throw new InvalidPdfException("Page %d could not be rendered".formatted(index + 1), e);
            }
        }
        @Override
        public void close() {
            try {
                document.close();
            }
            catch (IOException e) {
                log.warn("Closing PDF failed: {}", e.getMessage());
            }
            finally {
                IoUtils.deleteTree(workDir, log);
            }
        }
    }
    private final class ImageSession implements PdfSession {
        private final byte[] data;
        private final ImageInputStream input;
        private final ImageReader reader;
        private final int pages;
        ImageSession(Path file) throws IOException {
            data = Files.readAllBytes(file);
            input = ImageIO.createImageInputStream(file.toFile());
            Iterator<ImageReader> readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) {
                input.close();
                throw new IOException("Image format not supported");
            }
            reader = readers.next();
            boolean opened = false;
            try {
                reader.setInput(input);
                boolean tiff = reader.getFormatName().toLowerCase().startsWith("tif");
                pages = tiff ? reader.getNumImages(true) : 1;
                opened = true;
            }
            finally {
                if (!opened) {
                    close();
                }
            }
        }
        @Override
        public int pageCount() {
            return pages;
        }
        @Override
        public RenderedPage render(int index, Options options) {
            long started = System.nanoTime();
            try {
                if ((long) reader.getWidth(index) * reader.getHeight(index) > MAX_SOURCE_PIXELS) {
                    throw new InvalidPdfException("Image is too large");
                }
                BufferedImage source = read(index);
                BufferedImage page = fit(source);
                Map<String, String> report = new LinkedHashMap<>();
                report.put("resize", page == source ? "skipped (within max-side)" : "applied (%dx%d to %dx%d)".formatted(source.getWidth(), source.getHeight(), page.getWidth(), page.getHeight()));
                Processed result = ImagePipeline.process(page, true, options, blurLimits, report);
                logPage(index, source, result.image(), report, started);
                return new RenderedPage(png(result.image()), result.blurred());
            }
            catch (ApiException e) {
                throw e;
            }
            catch (IOException | RuntimeException e) {
                throw new InvalidPdfException("Image could not be read", e);
            }
        }
        private BufferedImage fit(BufferedImage image) {
            int longest = Math.max(image.getWidth(), image.getHeight());
            if (longest <= maxSide) {
                return image;
            }
            double scale = (double) maxSide / longest;
            int width = Math.max(1, (int) Math.round(image.getWidth() * scale));
            int height = Math.max(1, (int) Math.round(image.getHeight() * scale));
            return PageImages.redraw(image.getScaledInstance(width, height, java.awt.Image.SCALE_AREA_AVERAGING), width, height, BufferedImage.TYPE_3BYTE_BGR);
        }
        private BufferedImage read(int index) throws IOException {
            boolean jpeg = data.length > 2 && (data[0] & 0xFF) == 0xFF && (data[1] & 0xFF) == 0xD8;
            if (jpeg) {
                try (Mats.Scope scope = new Mats.Scope()) {
                    MatOfByte encoded = scope.add(new MatOfByte(data));
                    Mat m = scope.add(Imgcodecs.imdecode(encoded, Imgcodecs.IMREAD_COLOR));
                    if (!m.empty()) {
                        return Mats.toImage(m);
                    }
                }
            }
            return reader.read(index);
        }
        @Override
        public void close() {
            reader.dispose();
            try {
                input.close();
            }
            catch (IOException e) {
                log.warn("Closing image failed: {}", e.getMessage());
            }
        }
    }
    private static void logPage(int index, BufferedImage in, BufferedImage out, Map<String, String> report, long startedAtNanos) {
        StringBuilder steps = new StringBuilder();
        report.forEach((step, result) -> steps.append(" | ").append(step).append(": ").append(result));
        log.info("Page {}: in={}x{}, out={}x{}, {} ms{}", index + 1, in.getWidth(), in.getHeight(), out.getWidth(), out.getHeight(), IoUtils.elapsedMs(startedAtNanos), steps);
    }
    private static byte[] png(BufferedImage img) {
        try (Mats.Scope scope = new Mats.Scope()) {
            Mat m = scope.add(Mats.toMat(img));
            MatOfByte out = scope.add(new MatOfByte());
            MatOfInt settings = scope.add(new MatOfInt(Imgcodecs.IMWRITE_PNG_COMPRESSION, 1, Imgcodecs.IMWRITE_PNG_STRATEGY, Imgcodecs.IMWRITE_PNG_STRATEGY_RLE));
            Imgcodecs.imencode(".png", m, out, settings);
            return out.toArray();
        }
    }
}