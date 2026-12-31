package com.example.preprocess.service.pdf;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Image;
import java.awt.image.BufferedImage;

final class PageImages {
    private PageImages() {
    }
    static BufferedImage toGray(BufferedImage src) {
        if (src.getType() == BufferedImage.TYPE_BYTE_GRAY) {
            return src;
        }
        return redraw(src, src.getWidth(), src.getHeight(), BufferedImage.TYPE_BYTE_GRAY);
    }
    static BufferedImage redraw(Image src, int width, int height, int type) {
        BufferedImage out = new BufferedImage(width, height, type);
        Graphics2D g = out.createGraphics();
        try {
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, width, height);
            g.drawImage(src, 0, 0, null);
        }
        finally {
            g.dispose();
        }
        return out;
    }
}
