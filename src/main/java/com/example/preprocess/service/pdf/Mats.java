package com.example.preprocess.service.pdf;

import org.opencv.core.CvType;
import org.opencv.core.Mat;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferByte;
import java.util.ArrayList;
import java.util.List;

final class Mats {
    private Mats() {
    }
    static final class Scope implements AutoCloseable {
        private final List<Mat> mats = new ArrayList<>();
        <T extends Mat> T add(T mat) {
            mats.add(mat);
            return mat;
        }
        Mat mat() {
            return add(new Mat());
        }
        @Override
        public void close() {
            mats.forEach(Mat::release);
        }
    }
    static Mat toMat(BufferedImage image) {
        int type = image.getType() == BufferedImage.TYPE_BYTE_GRAY ? CvType.CV_8UC1 : CvType.CV_8UC3;
        Mat mat = new Mat(image.getHeight(), image.getWidth(), type);
        mat.put(0, 0, ((DataBufferByte) image.getRaster().getDataBuffer()).getData());
        return mat;
    }
    static BufferedImage toImage(Mat mat) {
        int type = mat.channels() == 1 ? BufferedImage.TYPE_BYTE_GRAY : BufferedImage.TYPE_3BYTE_BGR;
        BufferedImage out = new BufferedImage(mat.cols(), mat.rows(), type);
        mat.get(0, 0, ((DataBufferByte) out.getRaster().getDataBuffer()).getData());
        return out;
    }
}