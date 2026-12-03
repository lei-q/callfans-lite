package cn.callfans.social.api.config.api.utils;

import lombok.*;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.util.ArrayList;
import java.util.List;

/**
 * 基于 InputStream 的图片合并工具
 * 支持将多个图片流合并为单个图片流
 */
public class InputStreamImageMerger {

    /**
     * 合并配置
     */
    @Data
    @Builder
    @AllArgsConstructor
    @NoArgsConstructor
    public static class MergeConfig {
        // Getter 和 Setter
        private int imagesPerRow = 3;          // 每行图片数量
        private int spacing = 10;              // 图片间距
        private int padding = 20;              // 边距
        private Color backgroundColor = Color.WHITE; // 背景色
        private int maxWidth = 2000;           // 最大宽度限制
        private int maxHeight = 2000;          // 最大高度限制
        private String outputFormat = "PNG";   // 输出格式

    }

    /**
     * 合并结果
     */
    @Getter
    public static class MergeResult {
        private final BufferedImage mergedImage;
        private final byte[] imageData;
        private final Dimension imageSize;
        private final int imageCount;

        public MergeResult(BufferedImage mergedImage, byte[] imageData,
                           Dimension imageSize, int imageCount) {
            this.mergedImage = mergedImage;
            this.imageData = imageData;
            this.imageSize = imageSize;
            this.imageCount = imageCount;
        }

        public int getWidth() { return imageSize.width; }
        public int getHeight() { return imageSize.height; }
    }

    /**
     * 将多个图片流合并为一个图片流
     */
    public static MergeResult mergeImageStreams(List<InputStream> imageStreams,
                                                MergeConfig config) {
        return mergeImageStreams(imageStreams, config, true);
    }

    /**
     * 合并图片流（可控制是否关闭输入流）
     */
    public static MergeResult mergeImageStreams(List<InputStream> imageStreams,
                                                MergeConfig config,
                                                boolean closeInputStreams) {

        if (imageStreams == null || imageStreams.isEmpty()) {
            throw new IllegalArgumentException("图片流列表不能为空");
        }

        List<BufferedImage> images = new ArrayList<>();
        List<InputStream> streamsToClose = new ArrayList<>();

        try {
            // 1. 加载所有图片
            for (InputStream stream : imageStreams) {
                try {
                    BufferedImage image = ImageIO.read(stream);
                    if (image != null) {
                        images.add(image);
                        streamsToClose.add(stream);
                    } else {
                        System.err.println("警告：无法读取图片流，可能不是有效的图片格式");
                    }
                } catch (IOException e) {
                    System.err.println("警告：读取图片流失败: " + e.getMessage());
                }
            }

            if (images.isEmpty()) {
                return null;//("没有有效的图片可合并");
            }

            // 2. 计算画布尺寸
            Dimension canvasSize = calculateCanvasSize(images, config);

            // 3. 创建合并后的图片
            BufferedImage mergedImage = createMergedImage(images, canvasSize, config);

            // 4. 转换为字节数组
            byte[] imageData = convertToByteArray(mergedImage, config.getOutputFormat());

            return new MergeResult(mergedImage, imageData, canvasSize, images.size());

        } finally {
            // 5. 清理资源
            if (closeInputStreams) {
                closeAllStreams(streamsToClose);
            }
        }
    }

    /**
     * 计算画布尺寸
     */
    private static Dimension calculateCanvasSize(List<BufferedImage> images, MergeConfig config) {
        int totalImages = images.size();
        int imagesPerRow = Math.min(config.getImagesPerRow(), totalImages);

        // 计算最大图片尺寸
        int maxWidth = 0;
        int maxHeight = 0;

        for (BufferedImage image : images) {
            maxWidth = Math.max(maxWidth, image.getWidth());
            maxHeight = Math.max(maxHeight, image.getHeight());
        }

        // 计算网格参数
        int rows = (int) Math.ceil((double) totalImages / imagesPerRow);
        int cols = Math.min(totalImages, imagesPerRow);

        // 计算画布尺寸
        int canvasWidth = config.getPadding() * 2 + maxWidth * cols + config.getSpacing() * (cols - 1);
        int canvasHeight = config.getPadding() * 2 + maxHeight * rows + config.getSpacing() * (rows - 1);

        // 应用最大尺寸限制
        canvasWidth = Math.min(canvasWidth, config.getMaxWidth());
        canvasHeight = Math.min(canvasHeight, config.getMaxHeight());

        return new Dimension(canvasWidth, canvasHeight);
    }

    /**
     * 创建合并后的图片
     */
    private static BufferedImage createMergedImage(List<BufferedImage> images,
                                                   Dimension canvasSize,
                                                   MergeConfig config) {

        // 创建画布
        BufferedImage canvas = new BufferedImage(canvasSize.width, canvasSize.height, BufferedImage.TYPE_INT_RGB);

        Graphics2D g = canvas.createGraphics();

        // 设置渲染质量
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);

        // 填充背景
        g.setColor(config.getBackgroundColor());
        g.fillRect(0, 0, canvasSize.width, canvasSize.height);

        // 计算最大图片尺寸
        int maxWidth = 0;
        int maxHeight = 0;
        for (BufferedImage image : images) {
            maxWidth = Math.max(maxWidth, image.getWidth());
            maxHeight = Math.max(maxHeight, image.getHeight());
        }

        // 绘制图片
        int currentX = config.getPadding();
        int currentY = config.getPadding();
        int imagesPerRow = Math.min(config.getImagesPerRow(), images.size());

        for (int i = 0; i < images.size(); i++) {
            BufferedImage image = images.get(i);

            // 计算图片位置（居中）
            int x = currentX + (maxWidth - image.getWidth()) / 2;
            int y = currentY + (maxHeight - image.getHeight()) / 2;

            // 绘制图片
            g.drawImage(image, x, y, null);

            // 更新位置
            if ((i + 1) % imagesPerRow == 0) {
                // 换行
                currentX = config.getPadding();
                currentY += maxHeight + config.getSpacing();
            } else {
                currentX += maxWidth + config.getSpacing();
            }
        }

        g.dispose();
        return canvas;
    }

    /**
     * 将BufferedImage转换为字节数组
     */
    private static byte[] convertToByteArray(BufferedImage image, String format) {
        try (ByteArrayOutputStream baos = new ByteArrayOutputStream()) {
            boolean success = ImageIO.write(image, format, baos);
            if (!success) {
                throw new IOException("不支持的图片格式: " + format);
            }
            return baos.toByteArray();
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    /**
     * 关闭所有输入流
     */
    private static void closeAllStreams(List<InputStream> streams) {
        for (InputStream stream : streams) {
            try {
                if (stream != null) {
                    stream.close();
                }
            } catch (IOException e) {
                System.err.println("警告：关闭输入流失败: " + e.getMessage());
            }
        }
    }

    /**
     * 高级合并方法：支持图片预处理
     */
    public static MergeResult mergeImageStreamsWithResize(List<InputStream> imageStreams,
                                                          MergeConfig config,
                                                          int targetWidth,
                                                          int targetHeight) throws IOException {

        List<BufferedImage> processedImages = new ArrayList<>();
        List<InputStream> streamsToClose = new ArrayList<>();

        try {
            // 预处理图片：调整尺寸
            for (InputStream stream : imageStreams) {
                try {
                    BufferedImage originalImage = ImageIO.read(stream);
                    if (originalImage != null) {
                        BufferedImage resizedImage = resizeImage(originalImage, targetWidth, targetHeight);
                        processedImages.add(resizedImage);
                        streamsToClose.add(stream);
                    }
                } catch (IOException e) {
                    System.err.println("图片预处理失败: " + e.getMessage());
                }
            }

            if (processedImages.isEmpty()) {
                throw new IOException("没有有效的图片可合并");
            }

            // 使用处理后的图片进行合并
            Dimension canvasSize = calculateCanvasSize(processedImages, config);
            BufferedImage mergedImage = createMergedImage(processedImages, canvasSize, config);
            byte[] imageData = convertToByteArray(mergedImage, config.getOutputFormat());

            return new MergeResult(mergedImage, imageData, canvasSize, processedImages.size());

        } finally {
            closeAllStreams(streamsToClose);
        }
    }

    /**
     * 调整图片尺寸
     */
    private static BufferedImage resizeImage(BufferedImage originalImage, int targetWidth, int targetHeight) {
        BufferedImage resizedImage = new BufferedImage(targetWidth, targetHeight, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = resizedImage.createGraphics();

        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.drawImage(originalImage, 0, 0, targetWidth, targetHeight, null);
        g.dispose();

        return resizedImage;
    }

    /**
     * 从字节数组创建输入流列表
     */
    public static List<InputStream> createInputStreamsFromBytes(List<byte[]> imageBytesList) {
        List<InputStream> streams = new ArrayList<>();
        for (byte[] imageBytes : imageBytesList) {
            if (imageBytes != null && imageBytes.length > 0) {
                streams.add(new ByteArrayInputStream(imageBytes));
            }
        }
        return streams;
    }

    /**
     * 从Base64字符串创建输入流列表
     */
    public static List<InputStream> createInputStreamsFromBase64(List<String> base64Images) {
        List<InputStream> streams = new ArrayList<>();
        for (String base64 : base64Images) {
            if (base64 != null && !base64.trim().isEmpty()) {
                try {
                    // 清理Base64数据（移除data URL前缀）
                    String cleanBase64 = base64;
                    if (base64.contains("base64,")) {
                        cleanBase64 = base64.substring(base64.indexOf("base64,") + 7);
                    }

                    byte[] imageData = java.util.Base64.getDecoder().decode(cleanBase64);
                    streams.add(new ByteArrayInputStream(imageData));
                } catch (Exception e) {
                    System.err.println("Base64解码失败: " + e.getMessage());
                }
            }
        }
        return streams;
    }

    /**
     * 工具方法：将合并结果保存为文件
     */
    public static void saveMergeResultToFile(MergeResult result, File outputFile) throws IOException {
        try (FileOutputStream fos = new FileOutputStream(outputFile)) {
            fos.write(result.getImageData());
        }
    }

    /**
     * 工具方法：创建合并结果的输入流
     */
    public static InputStream createInputStreamFromMergeResult(MergeResult result) {
        return new ByteArrayInputStream(result.getImageData());
    }

    /**
     * 演示和测试方法
     */
    public static void main(String[] args) {
        System.out.println("=== InputStream 图片合并工具测试 ===");

        try {
            // 创建测试图片数据（模拟）
            List<InputStream> testStreams = createTestImageStreams();

            // 配置合并参数
            MergeConfig config = new MergeConfig();
            config.setImagesPerRow(3);
            config.setSpacing(15);
            config.setPadding(20);
            config.setBackgroundColor(Color.LIGHT_GRAY);
            config.setOutputFormat("PNG");

            System.out.println("开始合并 " + testStreams.size() + " 张图片...");

            // 执行合并
            MergeResult result = mergeImageStreams(testStreams, config);

            System.out.println("合并成功!");
            System.out.println("合并后图片尺寸: " + result.getWidth() + "x" + result.getHeight());
            System.out.println("图片数据大小: " + result.getImageData().length + " 字节");

            // 演示保存到文件
            File outputFile = new File("merged_result.png");
            saveMergeResultToFile(result, outputFile);
            System.out.println("结果已保存到: " + outputFile.getAbsolutePath());

            // 演示创建输入流
            InputStream mergedStream = createInputStreamFromMergeResult(result);
            System.out.println("已创建合并图片的输入流，可用长度: " + mergedStream.available());
            mergedStream.close();

        } catch (Exception e) {
            System.err.println("测试失败: " + e.getMessage());
            e.printStackTrace();
        }
    }

    /**
     * 创建测试图片流（模拟数据）
     */
    private static List<InputStream> createTestImageStreams() throws IOException {
        List<InputStream> streams = new ArrayList<>();

        // 创建几个简单的测试图片
        for (int i = 1; i <= 6; i++) {
            BufferedImage testImage = createTestImage(100 + i * 20, 80 + i * 15,
                    Color.getHSBColor(i * 0.15f, 0.7f, 0.9f), "图" + i);
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            ImageIO.write(testImage, "PNG", baos);
            streams.add(new ByteArrayInputStream(baos.toByteArray()));
        }

        return streams;
    }

    /**
     * 创建测试图片
     */
    private static BufferedImage createTestImage(int width, int height, Color color, String text) {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();

        // 填充背景
        g.setColor(color);
        g.fillRect(0, 0, width, height);

        // 绘制边框
        g.setColor(Color.BLACK);
        g.drawRect(0, 0, width - 1, height - 1);

        // 绘制文字
        g.setColor(Color.WHITE);
        g.setFont(new Font("宋体", Font.BOLD, 16));
        FontMetrics fm = g.getFontMetrics();
        int textWidth = fm.stringWidth(text);
        int textHeight = fm.getHeight();
        g.drawString(text, (width - textWidth) / 2, (height + textHeight) / 2 - fm.getDescent());

        g.dispose();
        return image;
    }
}