package com.example.preprocess.service.pdf;

import com.example.preprocess.dto.Options;

public interface PdfSession extends AutoCloseable {
    int pageCount();
    RenderedPage render(int index, Options options);
    @Override
    void close();
}