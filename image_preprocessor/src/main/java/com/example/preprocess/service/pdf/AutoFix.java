package com.example.preprocess.service.pdf;

import java.util.Arrays;
import org.opencv.core.*;
import org.opencv.imgproc.Imgproc;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

final class AutoFix {
    private static final double SHADE_RANGE = 40, NOISE = 1.0, SPREAD = 150, MAX_GAIN = 1.8;
    private static final double PAD_SHARE = 0.004;
    private static final int BLUR_SIDE = 1600, TILES = 8;
    private static final double SHARPEN_SIGMA = 1.5, SHARPEN_AMOUNT = 1.0;
    private static final int MIN_GROUP_MARK = 10;
    private static final int MIN_CONTRAST = 60;
    private static final double EDGE_BAND = 0.03;
    private static final int MIN_GROUP_INK = 60;
    private static final double ATTACH_GAP = 0.015;
    private AutoFix() {
    }
    static Mat enhance(Mat page, Map<String, String> report) {
        Mat gray = new Mat(), small = small(page, gray), bg = new Mat(), coarse = new Mat();
        Mat tiny = new Mat();
        Imgproc.resize(small, tiny, new Size(), 0.25, 0.25, Imgproc.INTER_AREA);
        Mat kernel = Imgproc.getStructuringElement(Imgproc.MORPH_RECT, new Size(9, 9));
        Imgproc.dilate(tiny, bg, kernel);
        Imgproc.resize(bg, coarse, new Size(16, 22), 0, 0, Imgproc.INTER_AREA);
        Core.MinMaxLocResult range = Core.minMaxLoc(coarse);
        double shade = range.maxVal - range.minVal;
        report.put("shadow", step(shade > SHADE_RANGE, "range=%.0f, limit=%.0f".formatted(shade, SHADE_RANGE)));
        if (shade > SHADE_RANGE) {
            evenLight(page, bg, range.maxVal);
            Imgproc.cvtColor(page, gray, Imgproc.COLOR_BGR2GRAY);
            small.release();
            small = small(page, gray);
        }
        int[] levels = levels(small);
        int low = levels[0], paper = levels[1];
        Mat median = new Mat(), diff = new Mat(), flat = new Mat(), erodeKernel = new Mat();
        Imgproc.medianBlur(small, median, 3);
        Core.absdiff(small, median, diff);
        Imgproc.threshold(median, flat, paper - 30, 255, Imgproc.THRESH_BINARY);
        Imgproc.erode(flat, flat, erodeKernel, new Point(-1, -1), 3);
        double noise = Core.mean(diff, flat).val[0];
        boolean noisy = noise > NOISE;
        report.put("noise", step(noisy, "level=%.2f, limit=%.1f".formatted(noise, NOISE)));
        if (noisy) {
            Imgproc.medianBlur(page, page, 3);
        }
        int spread = paper - low;
        report.put("contrast", step(spread > 20 && spread < SPREAD, "spread=%d, applied between 20 and %.0f".formatted(spread, SPREAD)));
        if (spread > 20 && spread < SPREAD) {
            double alpha = 255.0 / spread;
            page.convertTo(page, -1, alpha, -low * alpha);
        }
        for (Mat m : new Mat[] {gray, bg, coarse, tiny, kernel, median, diff, flat, erodeKernel}) {
            m.release();
        }
        return small;
    }
    private static String step(boolean applied, String detail) {
        return (applied ? "applied" : "skipped") + " (" + detail + ")";
    }
    static boolean isBlurred(java.awt.image.BufferedImage page) {
        Mat gray = Mats.toMat(page), small = shrink(gray), laplacian = new Mat();
        Imgproc.Laplacian(small, laplacian, CvType.CV_16S);
        double sharpness = variance(laplacian);
        for (Mat m : new Mat[] {gray, small, laplacian}) {
            m.release();
        }
        return sharpness < 300;
    }
    static double blurScore(Mat page) {
        Mat gray = new Mat(), laplacian = new Mat();
        Imgproc.cvtColor(page, gray, Imgproc.COLOR_BGR2GRAY);
        Mat small = shrink(gray, BLUR_SIDE);
        Imgproc.Laplacian(small, laplacian, CvType.CV_16S);
        List<Double> scores = new ArrayList<>();
        for (int y = 0; y < TILES; y++) {
            for (int x = 0; x < TILES; x++) {
                Rect tile = new Rect(x * small.cols() / TILES, y * small.rows() / TILES, small.cols() / TILES, small.rows() / TILES);
                if (tile.area() == 0) {
                    continue;
                }
                Mat ink = small.submat(tile), edges = laplacian.submat(tile);
                Core.MinMaxLocResult range = Core.minMaxLoc(ink);
                if (range.maxVal - range.minVal > MIN_CONTRAST) {
                    scores.add(variance(edges));
                }
                ink.release();
                edges.release();
            }
        }
        for (Mat m : new Mat[] {gray, small, laplacian}) {
            m.release();
        }
        scores.sort(null);
        return scores.isEmpty() ? -1 : scores.get(scores.size() / 2);
    }
    static void sharpen(Mat page) {
        Mat soft = new Mat();
        Imgproc.GaussianBlur(page, soft, new Size(), SHARPEN_SIGMA);
        Core.addWeighted(page, 1 + SHARPEN_AMOUNT, soft, -SHARPEN_AMOUNT, 0, page);
        soft.release();
    }
    private static double variance(Mat values) {
        MatOfDouble mean = new MatOfDouble(), deviation = new MatOfDouble();
        Core.meanStdDev(values, mean, deviation);
        double result = Math.pow(deviation.get(0, 0)[0], 2);
        mean.release();
        deviation.release();
        return result;
    }
    private static Mat small(Mat page, Mat gray) {
        Imgproc.cvtColor(page, gray, Imgproc.COLOR_BGR2GRAY);
        return shrink(gray);
    }
    private static Mat shrink(Mat gray) {
        return shrink(gray, 1000);
    }
    private static Mat shrink(Mat gray, int side) {
        Mat small = new Mat();
        double scale = Math.min(1, (double) side / Math.max(gray.cols(), gray.rows()));
        Imgproc.resize(gray, small, new Size(), scale, scale, Imgproc.INTER_AREA);
        return small;
    }
    private static int[] levels(Mat gray) {
        byte[] px = new byte[(int) gray.total()];
        gray.get(0, 0, px);
        int[] histogram = new int[256];
        for (byte b : px) {
            histogram[b & 0xFF]++;
        }
        int count = 0, low = -1, high = 255;
        for (int i = 0; i < 256; i++) {
            count += histogram[i];
            if (low < 0 && count >= px.length * 0.01) low = i;
            if (count >= px.length * 0.90) {
                high = i;
                break;
            }
        }
        return new int[] {low, high};
    }
    private static void evenLight(Mat page, Mat background, double target) {
        Mat smooth = new Mat(), gain = new Mat(), full = new Mat(), three = new Mat();
        Imgproc.GaussianBlur(background, smooth, new Size(), 2.5);
        smooth.convertTo(smooth, CvType.CV_32F);
        Core.divide(target * 128, smooth, gain);
        Core.min(gain, new Scalar(MAX_GAIN * 128), gain);
        gain.convertTo(gain, CvType.CV_8U);
        Imgproc.resize(gain, full, page.size(), 0, 0, Imgproc.INTER_LINEAR);
        Imgproc.cvtColor(full, three, Imgproc.COLOR_GRAY2BGR);
        Core.multiply(page, three, page, 1 / 128.0);
        for (Mat m : new Mat[] {smooth, gain, full, three}) {
            m.release();
        }
    }
    private static int[] darkest(Mat gray, Mat labels, int count) {
        int[] min = new int[count];
        Arrays.fill(min, 255);
        int w = gray.cols();
        int[] row = new int[w];
        byte[] pixels = new byte[w];
        for (int y = 0; y < gray.rows(); y++) {
            labels.get(y, 0, row);
            gray.get(y, 0, pixels);
            for (int x = 0; x < w; x++) {
                min[row[x]] = Math.min(min[row[x]], pixels[x] & 0xFF);
            }
        }
        return min;
    }
    private static boolean near(Rect box, List<Rect> others, double reach) {
        for (Rect o : others) {
            int dx = Math.max(box.x - (o.x + o.width), o.x - (box.x + box.width));
            int dy = Math.max(box.y - (o.y + o.height), o.y - (box.y + box.height));
            if (Math.max(dx, dy) <= reach) {
                return true;
            }
        }
        return false;
    }
    static Rect contentArea(Mat page, Mat small) {
        Mat ink = new Mat(), labels = new Mat(), stats = new Mat(), centres = new Mat();
        Mat kept = Mat.zeros(small.size(), CvType.CV_8UC1), joined = new Mat();
        Mat markLabels = new Mat();
        Mat kernel = Imgproc.getStructuringElement(Imgproc.MORPH_RECT, new Size(15, 15));
        int w = small.cols(), h = small.rows();
        Imgproc.adaptiveThreshold(small, ink, 255, Imgproc.ADAPTIVE_THRESH_MEAN_C, Imgproc.THRESH_BINARY_INV, 31, 15);
        int count = Imgproc.connectedComponentsWithStats(ink, labels, stats, centres);
        boolean[] keep = new boolean[count];
        boolean[] badge = new boolean[count];
        int[] darkest = darkest(small, labels, count);
        int faint = levels(small)[1] - MIN_CONTRAST;
        int[] area = new int[count];
        int[] s = new int[5];
        for (int i = 1; i < count; i++) {
            stats.get(i, 0, s);
            boolean onEdge = s[0] <= 2 || s[1] <= 2 || s[0] + s[2] >= w - 2 || s[1] + s[3] >= h - 2;
            boolean bar = s[2] > w / 2 || s[3] > h / 2;
            boolean sliver = s[2] <= 4 || s[3] <= 4;
            area[i] = s[4];
            boolean sideLine = s[3] > h / 4 && s[2] < w * 0.03 && (s[0] < w * EDGE_BAND || s[0] + s[2] > w * (1 - EDGE_BAND));
            boolean fold = s[4] > 200 && s[4] > 0.35 * s[2] * s[3] && s[2] < w * 0.15 && s[3] < h * 0.08 && s[3] >= h * 0.03 && s[2] < 2 * s[3] && (s[0] < w * 0.08 || s[0] + s[2] > w * 0.92) && (s[1] < h * 0.2 || s[1] + s[3] > h * 0.8);
            if (fold) {
                double up = (double) page.cols() / w;
                Imgproc.rectangle(page, new Point((s[0] - 2) * up, (s[1] - 2) * up),
                        new Point((s[0] + s[2] + 2) * up, (s[1] + s[3] + 2) * up), new Scalar(255, 255, 255), -1);
            }
            badge[i] = s[4] >= 150 && s[4] > 0.55 * s[2] * s[3] && s[2] >= 12 && s[2] <= 45 && s[3] >= 12 && s[3] <= 45 && s[0] > w * 0.5 && s[1] > h * 0.85;
            keep[i] = !fold && s[4] >= 4 && darkest[i] < faint && !sideLine && !(onEdge && (bar || sliver));
        }
        int[] row = new int[w];
        byte[] pixels = new byte[w];
        for (int y = 0; y < h; y++) {
            labels.get(y, 0, row);
            for (int x = 0; x < w; x++) {
                pixels[x] = keep[row[x]] ? (byte) 255 : 0;
            }
            kept.put(y, 0, pixels);
        }
        labels.copyTo(markLabels);
        Imgproc.dilate(kept, joined, kernel);
        int groups = Imgproc.connectedComponentsWithStats(joined, labels, stats, centres);
        boolean[] real = new boolean[groups];
        boolean[] stamp = new boolean[groups];
        int[] inkCount = new int[groups];
        int[] minX = new int[groups], minY = new int[groups], maxX = new int[groups], maxY = new int[groups];
        Arrays.fill(minX, w);
        Arrays.fill(minY, h);
        int[] mark = new int[w];
        for (int y = 0; y < h; y++) {
            labels.get(y, 0, row);
            markLabels.get(y, 0, mark);
            kept.get(y, 0, pixels);
            for (int x = 0; x < w; x++) {
                if (pixels[x] == 0) {
                    continue;
                }
                int g = row[x];
                real[g] |= area[mark[x]] >= MIN_GROUP_MARK;
                stamp[g] |= badge[mark[x]];
                inkCount[g]++;
                minX[g] = Math.min(minX[g], x);
                minY[g] = Math.min(minY[g], y);
                maxX[g] = Math.max(maxX[g], x + 1);
                maxY[g] = Math.max(maxY[g], y + 1);
            }
        }
        List<Rect> body = new ArrayList<>(), small1 = new ArrayList<>(), badges = new ArrayList<>();
        for (int g = 1; g < groups; g++) {
            if (!real[g]) {
                continue;
            }
            Rect box = new Rect(minX[g], minY[g], maxX[g] - minX[g], maxY[g] - minY[g]);
            if (stamp[g]) {
                badges.add(box);
            } else if (inkCount[g] >= MIN_GROUP_INK || box.height >= 25) {
                body.add(box);
            } else {
                small1.add(box);
            }
        }
        double reach = h * ATTACH_GAP;
        boolean grew = true;
        while (grew) {
            grew = false;
            for (Iterator<Rect> it = small1.iterator(); it.hasNext(); ) {
                Rect box = it.next();
                if (near(box, body, reach)) {
                    body.add(box);
                    it.remove();
                    grew = true;
                }
            }
        }
        for (Rect box : badges) {
            if (near(box, body, reach)) {
                body.add(box);
            }
        }
        int left = w, top = h, right = 0, bottom = 0;
        for (Rect box : body) {
            left = Math.min(left, box.x);
            top = Math.min(top, box.y);
            right = Math.max(right, box.x + box.width);
            bottom = Math.max(bottom, box.y + box.height);
        }
        for (Mat m : new Mat[] {ink, labels, stats, centres, kept, joined, kernel, markLabels}) {
            m.release();
        }
        if (right <= left || bottom <= top) {
            return new Rect(0, 0, page.cols(), page.rows());
        }
        double scale = (double) page.cols() / w;
        int pad = Math.max(8, (int) (PAD_SHARE * Math.max(page.cols(), page.rows())));
        int x = Math.max(0, (int) (left * scale) - pad), y = Math.max(0, (int) (top * scale) - pad);
        int x2 = Math.min(page.cols(), (int) Math.ceil(right * scale) + pad);
        int y2 = Math.min(page.rows(), (int) Math.ceil(bottom * scale) + pad);
        return new Rect(x, y, x2 - x, y2 - y);
    }
}