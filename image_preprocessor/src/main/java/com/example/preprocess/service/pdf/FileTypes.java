package com.example.preprocess.service.pdf;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import com.example.preprocess.exception.InvalidPdfException;
import com.example.preprocess.util.IoUtils;

final class FileTypes {
    enum Kind { PDF, IMAGE, OFFICE }
    record FileType(Kind kind, String extension) {
    }
    private static final Set<String> OLE_EXTENSIONS = Set.of("doc", "dot", "xls", "xlt", "ppt", "pps", "pot");
    private static final Set<String> TEXT_EXTENSIONS = Set.of("txt", "csv");
    private static final String SUPPORTED = "PDF, PNG, JPG, GIF, BMP, TIFF, WEBP, DOC, DOCX, XLS, XLSX, PPT, PPTX, ODT, ODS, ODP, RTF, TXT, CSV";
    private FileTypes() {
    }
    static FileType detect(Path file) {
        byte[] head;
        try (InputStream in = Files.newInputStream(file)) {
            head = in.readNBytes(1024);
        }
        catch (IOException e) {
            throw new InvalidPdfException("Uploaded file could not be read", e);
        }
        if (head.length == 0) {
            throw new InvalidPdfException("File is empty");
        }
        if (starts(head, "%PDF")) {
            return new FileType(Kind.PDF, null);
        }
        if (isImage(head)) {
            return new FileType(Kind.IMAGE, null);
        }
        if (starts(head, "{\\rtf")) {
            return new FileType(Kind.OFFICE, "rtf");
        }
        String extension = IoUtils.extension(file.getFileName().toString());
        if (starts(head, "PK\u0003\u0004")) {
            String zipped = zipType(file);
            if (zipped != null) {
                return new FileType(Kind.OFFICE, zipped);
            }
        }
        if (matches(head, 0, 0xD0, 0xCF, 0x11, 0xE0) && OLE_EXTENSIONS.contains(extension)) {
            return new FileType(Kind.OFFICE, extension);
        }
        if (TEXT_EXTENSIONS.contains(extension) && !containsZero(head)) {
            return new FileType(Kind.OFFICE, extension);
        }
        throw new InvalidPdfException("Unsupported file type. Supported: " + SUPPORTED);
    }
    private static String zipType(Path file) {
        try (ZipFile zip = new ZipFile(file.toFile())) {
            if (zip.getEntry("word/document.xml") != null) {
                return "docx";
            }
            if (zip.getEntry("ppt/presentation.xml") != null) {
                return "pptx";
            }
            if (zip.getEntry("xl/workbook.xml") != null) {
                return "xlsx";
            }
            ZipEntry mime = zip.getEntry("mimetype");
            if (mime == null) {
                return null;
            }
            try (InputStream in = zip.getInputStream(mime)) {
                String type = new String(in.readNBytes(100), StandardCharsets.US_ASCII).strip();
                return switch (type) {
                    case "application/vnd.oasis.opendocument.text" -> "odt";
                    case "application/vnd.oasis.opendocument.spreadsheet" -> "ods";
                    case "application/vnd.oasis.opendocument.presentation" -> "odp";
                    default -> null;
                };
            }
        } catch (IOException e) {
            throw new InvalidPdfException("File is damaged and could not be opened", e);
        }
    }
    private static boolean isImage(byte[] h) {
        return matches(h, 0, 0x89, 'P', 'N', 'G') || matches(h, 0, 0xFF, 0xD8, 0xFF) || starts(h, "GIF8") || starts(h, "BM") && h.length > 26 && h[6] == 0 && h[7] == 0 && h[8] == 0 && h[9] == 0 || matches(h, 0, 'I', 'I', 42, 0) || matches(h, 0, 'M', 'M', 0, 42) || starts(h, "RIFF") && matches(h, 8, 'W', 'E', 'B', 'P');
    }
    private static boolean starts(byte[] head, String prefix) {
        byte[] p = prefix.getBytes(StandardCharsets.US_ASCII);
        return head.length >= p.length && Arrays.equals(head, 0, p.length, p, 0, p.length);
    }
    private static boolean matches(byte[] head, int offset, int... expected) {
        if (head.length < offset + expected.length) {
            return false;
        }
        for (int i = 0; i < expected.length; i++) {
            if (head[offset + i] != (byte) expected[i]) {
                return false;
            }
        }
        return true;
    }
    private static boolean containsZero(byte[] head) {
        for (byte b : head) {
            if (b == 0) {
                return true;
            }
        }
        return false;
    }
}