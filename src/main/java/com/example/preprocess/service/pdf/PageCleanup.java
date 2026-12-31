package com.example.preprocess.service.pdf;

import static com.example.preprocess.service.pdf.Mats.toMat;
import java.awt.image.BufferedImage;
import org.opencv.core.Core;
import org.opencv.core.CvType;
import org.opencv.core.Mat;
import org.opencv.core.Point;
import org.opencv.core.Size;
import org.opencv.imgproc.Imgproc;

final class PageCleanup {
    private static final double COARSE_STEP = 0.6;
    private static final double FINE_STEP = 0.2;
    private static final int COARSE_STEPS = 12;
    private PageCleanup() {
    }
    static double skewAngle(BufferedImage gray) {
        Mat src = toMat(gray);
        Mat small = new Mat();
        Mat ink = new Mat();
        try {
            double scale = 800.0 / Math.max(src.cols(), src.rows());
            Imgproc.resize(src, small, new Size(), scale, scale, Imgproc.INTER_AREA);
            Imgproc.threshold(small, ink, 0, 255, Imgproc.THRESH_BINARY_INV | Imgproc.THRESH_OTSU);
            double level = score(ink, 0);
            double bestScore = level;
            double best = 0;
            for (int i = -COARSE_STEPS; i <= COARSE_STEPS; i++) {
                double s = score(ink, i * COARSE_STEP);
                if (s > bestScore) {
                    bestScore = s;
                    best = i * COARSE_STEP;
                }
            }
            double coarse = best;
            for (int i = -2; i <= 2; i++) {
                double s = i == 0 ? bestScore : score(ink, coarse + i * FINE_STEP);
                if (s > bestScore) {
                    bestScore = s;
                    best = coarse + i * FINE_STEP;
                }
            }
            return bestScore > level * 1.03 ? best : 0;
        }
        finally {
            src.release();
            small.release();
            ink.release();
        }
    }
    private static double score(Mat ink, double angle) {
        Mat turn = Imgproc.getRotationMatrix2D(new Point(ink.cols() / 2.0, ink.rows() / 2.0), angle, 1.0);
        Mat turned = new Mat();
        Mat sum = new Mat();
        try {
            Imgproc.warpAffine(ink, turned, turn, ink.size(), Imgproc.INTER_NEAREST);
            Core.reduce(turned, sum, 1, Core.REDUCE_SUM, CvType.CV_64F);
            double[] p = new double[(int) sum.total()];
            sum.get(0, 0, p);
            double total = 0;
            for (int i = 1; i < p.length; i++) {
                total += (p[i] - p[i - 1]) * (p[i] - p[i - 1]);
            }
            return total;
        }
        finally {
            turn.release();
            turned.release();
            sum.release();
        }
    }
}