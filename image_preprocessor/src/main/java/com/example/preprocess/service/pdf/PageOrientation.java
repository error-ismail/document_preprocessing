package com.example.preprocess.service.pdf;

import static com.example.preprocess.service.pdf.Mats.toMat;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import org.opencv.core.Core;
import org.opencv.core.Mat;
import org.opencv.core.Size;
import org.opencv.imgproc.Imgproc;

final class PageOrientation {
    private static final int WORK_SIDE = 1600;
    private static final double SIDEWAYS_RATIO = 1.15;
    private static final double FLIP_MARGIN = 0.04;
    private static final double MARK_MARGIN = 0.5;
    private static final int MIN_MARKS = 10;
    private PageOrientation() {}
    static int detect(BufferedImage gray) {
        List<Mat> mats = new ArrayList<>();
        try {
            Mat ink = textInk(gray, mats);
            int base = 0;
            if (blobs(ink, new Size(12, 1), mats) > blobs(ink, new Size(1, 12), mats) * SIDEWAYS_RATIO) {
                base = 90;
                Mat turned = add(mats);
                Core.rotate(ink, turned, Core.ROTATE_90_CLOCKWISE);
                ink = turned;
            }
            return upsideDown(ink, mats) ? base + 180 : base;
        }
        finally {
            mats.forEach(Mat::release);
        }
    }
    private static Mat add(List<Mat> mats) {
        Mat m = new Mat();
        mats.add(m);
        return m;
    }
    private static Mat textInk(BufferedImage gray, List<Mat> mats) {
        Mat src = toMat(gray);
        mats.add(src);
        double scale = (double) WORK_SIDE / Math.max(src.cols(), src.rows());
        Mat work = add(mats);
        Imgproc.resize(src, work, new Size(), scale, scale, Imgproc.INTER_AREA);
        Mat ink = add(mats);
        Imgproc.threshold(work, ink, 0, 255, Imgproc.THRESH_BINARY_INV | Imgproc.THRESH_OTSU);
        Mat lines = add(mats);
        Mat one = add(mats);
        for (Size size : new Size[] {new Size(45, 1), new Size(1, 45)}) {
            Mat kernel = Imgproc.getStructuringElement(Imgproc.MORPH_RECT, size);
            mats.add(kernel);
            Imgproc.morphologyEx(ink, one, Imgproc.MORPH_OPEN, kernel);
            if (lines.empty()) {
                one.copyTo(lines);
            }
            else {
                Core.bitwise_or(lines, one, lines);
            }
        }
        Mat text = add(mats);
        Core.subtract(ink, lines, text);
        return text;
    }
    private static int blobs(Mat ink, Size join, List<Mat> mats) {
        return components(ink, join, add(mats), mats) - 1;
    }
    private static int components(Mat ink, Size join, Mat stats, List<Mat> mats) {
        Mat joined = add(mats);
        Mat kernel = Imgproc.getStructuringElement(Imgproc.MORPH_RECT, join);
        mats.add(kernel);
        Imgproc.dilate(ink, joined, kernel);
        return Imgproc.connectedComponentsWithStats(joined, add(mats), stats, add(mats));
    }
    private static boolean upsideDown(Mat ink, List<Mat> mats) {
        Mat wordStats = add(mats);
        Mat letterStats = add(mats);
        int words = components(ink, new Size(8, 1), wordStats, mats);
        int letters = components(ink, new Size(1, 1), letterStats, mats);
        int[] all = new int[letters * 5];
        letterStats.get(0, 0, all);
        long tops = 0;
        long bottoms = 0;
        int[] w = new int[5];
        for (int i = 1; i < words; i++) {
            wordStats.get(i, 0, w);
            if (w[3] < 9 || w[3] > 70 || w[2] < w[3] * 2) {
                continue;
            }
            List<int[]> inside = new ArrayList<>();
            for (int j = 1; j < letters; j++) {
                int x = all[j * 5], y = all[j * 5 + 1], h = all[j * 5 + 3];
                if (x >= w[0] && x < w[0] + w[2] && y >= w[1] && y + h <= w[1] + w[3] && h >= w[3] / 3) {
                    inside.add(new int[] {y, y + h});
                }
            }
            if (inside.size() < 4) {
                continue;
            }
            int top = median(inside, 0);
            int bottom = median(inside, 1);
            for (int[] l : inside) {
                if (Math.abs(l[0] - top) <= 1) {
                    tops++;
                }
                if (Math.abs(l[1] - bottom) <= 1) {
                    bottoms++;
                }
            }
        }
        double letterCue = tops + bottoms > 50 ? (double) (tops - bottoms) / (tops + bottoms) : 0;
        if (Math.abs(letterCue) > FLIP_MARGIN) {
            return letterCue > 0;
        }
        double markCue = punctuationCue(wordStats, words, all, letters);
        if (Math.abs(markCue) > MARK_MARGIN) {
            return markCue < 0;
        }
        return flushRight(ink, mats);
    }
    private static double punctuationCue(Mat wordStats, int words, int[] all, int letters) {
        int low = 0;
        int high = 0;
        int[] w = new int[5];
        for (int i = 1; i < words; i++) {
            wordStats.get(i, 0, w);
            if (w[3] < 9 || w[3] > 70 || w[2] < w[3] * 2) {
                continue;
            }
            for (int j = 1; j < letters; j++) {
                int x = all[j * 5], y = all[j * 5 + 1], width = all[j * 5 + 2], h = all[j * 5 + 3];
                boolean inside = x >= w[0] && x < w[0] + w[2] && y >= w[1] && y + h <= w[1] + w[3];
                if (!inside || h > w[3] * 0.4 || width > w[3] * 0.4 || all[j * 5 + 4] < 3
                        || stacked(all, letters, j, w)) {
                    continue;
                }
                double centre = (y + h / 2.0 - w[1]) / w[3];
                if (centre > 0.65) low++;
                if (centre < 0.35) high++;
            }
        }
        return low + high >= MIN_MARKS ? (double) (low - high) / (low + high) : 0;
    }
    private static boolean stacked(int[] all, int letters, int j, int[] word) {
        int x = all[j * 5], width = all[j * 5 + 2];
        for (int k = 1; k < letters; k++) {
            int ox = all[k * 5], oy = all[k * 5 + 1];
            if (k != j && oy >= word[1] && oy < word[1] + word[3] && ox < x + width && x < ox + all[k * 5 + 2]) {
                return true;
            }
        }
        return false;
    }
    private static boolean flushRight(Mat ink, List<Mat> mats) {
        Mat stats = add(mats);
        int count = components(ink, new Size(25, 1), stats, mats);
        List<int[]> lines = new ArrayList<>();
        int[] s = new int[5];
        for (int i = 1; i < count; i++) {
            stats.get(i, 0, s);
            if (s[3] >= 9 && s[3] <= 70 && s[2] >= s[3] * 5) {
                lines.add(new int[] {s[0], s[0] + s[2]});
            }
        }
        int left = largestCluster(lines, 0);
        int right = largestCluster(lines, 1);
        return right >= 5 && right >= left * 1.5;
    }
    private static int largestCluster(List<int[]> lines, int edge) {
        int best = 0;
        for (int[] a : lines) {
            best = Math.max(best, (int) lines.stream().filter(b -> Math.abs(a[edge] - b[edge]) <= 12).count());
        }
        return best;
    }
    private static int median(List<int[]> values, int index) {
        return values.stream().mapToInt(v -> v[index]).sorted().toArray()[values.size() / 2];
    }
}