package com.example.preprocess.service.pdf;
import com.example.preprocess.dto.Options;
import org.opencv.core.*;
import org.opencv.imgproc.Imgproc;
import java.awt.image.BufferedImage;
import java.util.*;

final class ImagePipeline {
    private static final double SOLID_BLACK = 80;
    private ImagePipeline() {
    }
    static Processed process(BufferedImage input, boolean photo, Options o, BlurLimits limits, Map<String, String> report) {
        BufferedImage image = toBgr(input);
        if (photo) {
            BufferedImage flat = flatten(image);
            report.put("perspective", flat == image ? "skipped (no clear sheet found)" : "applied");
            image = flat;
        } else {
            report.put("perspective", "skipped (PDF or office page)");
        }
        BufferedImage analysis = PageImages.toGray(image);
        int turn = PageOrientation.detect(analysis);
        if (turn >= 180 && AutoFix.isBlurred(analysis)) {
            turn -= 180;
            report.put("flip", "skipped (page too blurred to judge upside down)");
        }
        report.put("rotation", turn == 0 ? "skipped (upright)" : "applied (%d degrees)".formatted(turn));
        if (turn != 0) {
            image = turn(image, turn);
            analysis = PageImages.toGray(image);
        }
        double angle = PageCleanup.skewAngle(analysis);
        report.put("deskew", "%s (angle=%.1f, limit=0.3)".formatted(Math.abs(angle) >= 0.3 ? "applied" : "skipped", angle));
        if (Math.abs(angle) >= 0.3) {
            image = deskew(image, angle);
        }
        boolean blurred;
        try (Mats.Scope scope = new Mats.Scope()) {
            Mat page = scope.add(Mats.toMat(image));
            double score = AutoFix.blurScore(page);
            Mat measured = scope.add(AutoFix.enhance(page, report));
            blurred = score >= 0 && score < limits.severe();
            if (score >= limits.severe() && score < limits.mild()) {
                AutoFix.sharpen(page);
                report.put("blur", "mild, sharpened (score=%.0f)".formatted(score));
            }
            else {
                report.put("blur", blurred ? "severe, warned (score=%.0f)".formatted(score) : "skipped (score=%.0f)".formatted(score));
            }
            if (o.crop()) {
                Rect area = AutoFix.contentArea(page, measured);
                report.put("crop", "%s (%dx%d to %dx%d, left=%d top=%d right=%d bottom=%d)".formatted(area.width < page.cols() || area.height < page.rows() ? "applied" : "skipped", page.cols(), page.rows(), area.width, area.height, area.x, area.y, page.cols() - area.x - area.width, page.rows() - area.y - area.height));
                Mat view = scope.add(page.submat(area));
                page = scope.add(view.clone());
            }
            else {
                report.put("crop", "skipped (crop=false)");
            }
            report.put("mode", o.mode().name());
            image = Mats.toImage(page);
        }
        if (o.mode() == Options.Mode.COLOR) {
            return new Processed(image, blurred);
        }
        BufferedImage gray = PageImages.toGray(image);
        return new Processed(o.mode() == Options.Mode.BW ? binarize(gray) : gray, blurred);
    }
    private static BufferedImage toBgr(BufferedImage src) {
        if (src.getType() == BufferedImage.TYPE_3BYTE_BGR && src.getRaster().getParent() == null) {
            return src;
        }
        return PageImages.redraw(src, src.getWidth(), src.getHeight(), BufferedImage.TYPE_3BYTE_BGR);
    }
    private static BufferedImage turn(BufferedImage img, int degrees) {
        try (Mats.Scope scope = new Mats.Scope()) {
            Mat src = scope.add(Mats.toMat(img)), dst = scope.mat();
            Core.rotate(src, dst, degrees == 90 ? Core.ROTATE_90_CLOCKWISE : degrees == 180 ? Core.ROTATE_180 : Core.ROTATE_90_COUNTERCLOCKWISE);
            return Mats.toImage(dst);
        }
    }
    private static BufferedImage deskew(BufferedImage img, double angle) {
        try (Mats.Scope scope = new Mats.Scope()) {
            Mat src = scope.add(Mats.toMat(img)), dst = scope.mat();
            double rad = Math.toRadians(Math.abs(angle));
            int w = (int) Math.ceil(src.cols() * Math.cos(rad) + src.rows() * Math.sin(rad));
            int h = (int) Math.ceil(src.cols() * Math.sin(rad) + src.rows() * Math.cos(rad));
            Mat m = scope.add(Imgproc.getRotationMatrix2D(new Point(src.cols() / 2.0, src.rows() / 2.0), angle, 1));
            m.put(0, 2, m.get(0, 2)[0] + (w - src.cols()) / 2.0);
            m.put(1, 2, m.get(1, 2)[0] + (h - src.rows()) / 2.0);
            Imgproc.warpAffine(src, dst, m, new Size(w, h), Imgproc.INTER_CUBIC, Core.BORDER_CONSTANT, new Scalar(255, 255, 255));
            return Mats.toImage(dst);
        }
    }
    private static BufferedImage flatten(BufferedImage img) {
        List<Mat> used = new ArrayList<>();
        try {
            return flatten(img, used);
        } finally {
            used.forEach(Mat::release);
        }
    }
    private static BufferedImage flatten(BufferedImage img, List<Mat> used) {
        Mat src = Mats.toMat(img), gray = new Mat(), small = new Mat(), paper = new Mat(), hierarchy = new Mat();
        used.addAll(List.of(src, gray, small, paper, hierarchy));
        Imgproc.cvtColor(src, gray, Imgproc.COLOR_BGR2GRAY);
        double scale = 800.0 / Math.max(src.cols(), src.rows());
        Imgproc.resize(gray, small, new Size(), scale, scale, Imgproc.INTER_AREA);
        Imgproc.GaussianBlur(small, paper, new Size(5, 5), 0);
        Imgproc.threshold(paper, paper, 0, 255, Imgproc.THRESH_BINARY | Imgproc.THRESH_OTSU);
        List<MatOfPoint> contours = new ArrayList<>();
        Imgproc.findContours(paper, contours, hierarchy, Imgproc.RETR_EXTERNAL, Imgproc.CHAIN_APPROX_SIMPLE);
        used.addAll(contours);
        MatOfPoint largest = contours.stream().max(Comparator.comparingDouble(c -> Imgproc.contourArea(c))).orElse(null);
        if (largest == null) {
            return img;
        }
        double share = Imgproc.contourArea(largest) / small.total();
        MatOfPoint2f curve = new MatOfPoint2f(largest.toArray()), quad = new MatOfPoint2f();
        used.addAll(List.of(curve, quad));
        Imgproc.approxPolyDP(curve, quad, 0.02 * Imgproc.arcLength(curve, true), true);
        if (share < 0.25 || share > 0.97 || quad.total() != 4) {
            return img;
        }
        Mat mask = Mat.zeros(small.size(), CvType.CV_8UC1);
        MatOfPoint corners = new MatOfPoint(quad.toArray());
        used.addAll(List.of(mask, corners));
        Imgproc.fillConvexPoly(mask, corners, new Scalar(255));
        double inside = Core.mean(small, mask).val[0];
        Core.bitwise_not(mask, mask);
        if (inside - Core.mean(small, mask).val[0] < 40) {
            return img;
        }
        if (!Imgproc.isContourConvex(corners)) {
            return img;
        }
        Point[] p = quad.toArray();
        for (Point q : p) {
            q.x /= scale;
            q.y /= scale;
        }
        Arrays.sort(p, Comparator.comparingDouble(q -> q.x + q.y));
        Point tl = p[0], br = p[3];
        Point tr = p[1].x - p[1].y > p[2].x - p[2].y ? p[1] : p[2];
        Point bl = tr == p[1] ? p[2] : p[1];
        double w = Math.max(distance(tl, tr), distance(bl, br));
        double h = Math.max(distance(tl, bl), distance(tr, br));
        MatOfPoint2f from = new MatOfPoint2f(tl, tr, br, bl);
        MatOfPoint2f to = new MatOfPoint2f(new Point(0, 0), new Point(w, 0), new Point(w, h), new Point(0, h));
        Mat warp = Imgproc.getPerspectiveTransform(from, to);
        used.addAll(List.of(from, to, warp));
        Mat dst = new Mat();
        used.add(dst);
        Imgproc.warpPerspective(src, dst, warp, new Size(w, h), Imgproc.INTER_CUBIC);
        return Mats.toImage(dst);
    }
    private static double distance(Point a, Point b) {
        return Math.hypot(a.x - b.x, a.y - b.y);
    }
    private static BufferedImage binarize(BufferedImage gray) {
        try (Mats.Scope scope = new Mats.Scope()) {
            Mat src = scope.add(Mats.toMat(gray)), dst = scope.mat(), solid = scope.mat();
            Imgproc.adaptiveThreshold(src, dst, 255, Imgproc.ADAPTIVE_THRESH_GAUSSIAN_C, Imgproc.THRESH_BINARY, 41, 15);
            Imgproc.threshold(src, solid, SOLID_BLACK, 255, Imgproc.THRESH_BINARY);
            Core.bitwise_and(dst, solid, dst);
            return Mats.toImage(dst);
        }
    }
}