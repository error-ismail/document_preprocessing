package com.example.preprocess.controller;

import com.example.preprocess.dto.Options;
import com.example.preprocess.dto.PreprocessResult;
import com.example.preprocess.exception.BadRequestException;
import com.example.preprocess.exception.StorageException;
import jakarta.servlet.http.HttpServletResponse;
import com.example.preprocess.service.PreprocessService;
import com.example.preprocess.util.IoUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api")
public class PreprocessController {
    private static final Logger log = LoggerFactory.getLogger(PreprocessController.class);
    private final PreprocessService service;
    public PreprocessController(PreprocessService service) {
        this.service = service;
    }
    @PostMapping(value = "/preprocess", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public void preprocess(@RequestParam("file") MultipartFile file, @RequestParam(defaultValue = "COLOR") String mode, @RequestParam(defaultValue = "true") boolean crop, HttpServletResponse response) throws IOException {
        Options.Mode chosen;
        try {
            chosen = Options.Mode.valueOf(mode.toUpperCase(Locale.ROOT));
        }
        catch (IllegalArgumentException e) {
            throw new BadRequestException("mode must be color, gray or bw");
        }
        PreprocessResult result;
        Path input = saveToTempFile(file);
        try {
            result = service.preprocess(input, new Options(chosen, crop));
        }
        finally {
            IoUtils.deleteQuietly(input, log);
        }
        try {
            response.setContentType(result.zip() ? "application/zip" : MediaType.IMAGE_PNG_VALUE);
            response.setHeader(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=" + (result.zip() ? "pages.zip" : "page.png"));
            response.setContentLengthLong(Files.size(result.file()));
            if (!result.blurredPages().isEmpty()) {
                response.setHeader("X-Blurred-Pages", result.blurredPages().stream().map(String::valueOf).collect(Collectors.joining(",")));
            }
            Files.copy(result.file(), response.getOutputStream());
        }
        finally {
            IoUtils.deleteQuietly(result.file(), log);
        }
    }
    private static Path saveToTempFile(MultipartFile file) {
        String ext = IoUtils.extension(file.getOriginalFilename());
        Path temp = null;
        try {
            temp = Files.createTempFile("upload-", ext.matches("[a-z0-9]{1,5}") ? "." + ext : ".bin");
            file.transferTo(temp);
            return temp;
        }
        catch (IOException e) {
            if (temp != null) {
                IoUtils.deleteQuietly(temp, log);
            }
            throw new StorageException("Server could not store the uploaded file", e);
        }
    }
}