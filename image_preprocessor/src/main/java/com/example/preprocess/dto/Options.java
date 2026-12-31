package com.example.preprocess.dto;

public record Options(Mode mode, boolean crop) {
    public enum Mode { COLOR, GRAY, BW }
}
