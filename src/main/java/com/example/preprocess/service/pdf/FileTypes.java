package com.example.preprocess.service.pdf;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.zip.ZipFile;
import com.example.preprocess.exception.InvalidPdfException;
import com.example.preprocess.util.IoUtils;

final class FileTypes {
    enum Kind { PDF, IMAGE, OFFICE }
    record FileType(Kind kind, String extension) {
    }
    private static final String SUPPORTED = "PDF, DOC, DOCX, PNG, JPG, GIF, BMP, TIFF, WEBP";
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
        if (isImage(head)) {
            return new FileType(Kind.IMAGE, null);
        }
        String extension = IoUtils.extension(file.getFileName().toString());
        if (starts(head, "PK\u0003\u0004")) {
            if (isDocx(file)) {
                return new FileType(Kind.OFFICE, "docx");
            }
        }
        else if (matches(head, 0, 0xD0, 0xCF, 0x11, 0xE0)) {
            if ("doc".equals(extension)) {
                return new FileType(Kind.OFFICE, "doc");
            }
            if ("docx".equals(extension)) {
                throw new InvalidPdfException("Document is password protected");
            }
        }
        else if (new String(head, StandardCharsets.ISO_8859_1).contains("%PDF-")) {
            return new FileType(Kind.PDF, null);
        }
        throw new InvalidPdfException("Unsupported file type. Supported: " + SUPPORTED);
    }
    private static boolean isDocx(Path file) {
        try (ZipFile zip = new ZipFile(file.toFile())) {
            return zip.getEntry("word/document.xml") != null;
        }
        catch (IOException e) {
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