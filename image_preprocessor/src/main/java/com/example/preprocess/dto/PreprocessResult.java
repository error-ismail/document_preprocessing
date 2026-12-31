package com.example.preprocess.dto;

import java.nio.file.Path;
import java.util.List;

public record PreprocessResult(Path file, boolean zip, int pages, List<Integer> blurredPages) {
}