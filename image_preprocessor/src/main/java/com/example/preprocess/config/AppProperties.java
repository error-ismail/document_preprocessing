package com.example.preprocess.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties(prefix = "app")
public record AppProperties(@DefaultValue("300") int dpi, @DefaultValue("3500") int maxSide, @DefaultValue("100") int maxPages, @DefaultValue("2") int maxParallel, @DefaultValue("soffice") String sofficePath, @DefaultValue("120") int convertTimeoutSeconds, @DefaultValue("900") double blurMild, @DefaultValue("100") double blurSevere) {
}