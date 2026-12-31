package com.example.preprocess.service.pdf;

import java.nio.file.Path;

public interface PdfRenderer {
    PdfSession open(Path file);
}