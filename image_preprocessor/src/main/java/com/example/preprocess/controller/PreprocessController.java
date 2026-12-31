package com.example.preprocess.controller;

import com.example.preprocess.dto.Options;
import com.example.preprocess.dto.PreprocessResult;
import com.example.preprocess.exception.StorageException;
import com.example.preprocess.service.PreprocessService;
import com.example.preprocess.util.IoUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;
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
    public ResponseEntity<StreamingResponseBody> preprocess(@RequestParam("file") MultipartFile file, @RequestParam(defaultValue = "COLOR") String mode, @RequestParam(defaultValue = "true") boolean crop) {
        Options.Mode chosen;
        try {
            chosen = Options.Mode.valueOf(mode.toUpperCase(Locale.ROOT));
        }
        catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().build();
        }
        PreprocessResult result;
        Path input = saveToTempFile(file);
        try {
            result = service.preprocess(input, new Options(chosen, crop));
        }
        finally {
            IoUtils.deleteQuietly(input, log);
        }
        StreamingResponseBody body = out -> {
            try {
                Files.copy(result.file(), out);
            }
            finally {
                IoUtils.deleteQuietly(result.file(), log);
            }
        };
        var response = ResponseEntity.ok().contentType(result.zip() ? MediaType.parseMediaType("application/zip") : MediaType.IMAGE_PNG).header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=" + (result.zip() ? "pages.zip" : "page.png"));
        if (!result.blurredPages().isEmpty()) {
            response.header("X-Blurred-Pages", result.blurredPages().stream().map(String::valueOf).collect(Collectors.joining(",")));
        }
        return response.body(body);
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