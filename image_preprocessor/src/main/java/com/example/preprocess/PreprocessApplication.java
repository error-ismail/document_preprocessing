package com.example.preprocess;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class PreprocessApplication {
    public static void main(String[] args) {
        SpringApplication.run(PreprocessApplication.class, args);
    }
}