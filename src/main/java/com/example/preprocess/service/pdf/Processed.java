package com.example.preprocess.service.pdf;

import java.awt.image.BufferedImage;

record Processed(BufferedImage image, boolean blurred) {
}