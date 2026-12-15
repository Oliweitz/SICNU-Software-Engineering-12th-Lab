package com.example.module.evaluate.support;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Map;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 板书截图分析单元测试：用合成图片验证指标方向与健壮性 */
class BoardImageAnalyzerTest {

    @Test
    @DisplayName("规整板书：行整齐度与综合分明显高于空白图")
    void neatBoardScoresHigherThanBlank() throws IOException {
        Map<String, Double> neat = BoardImageAnalyzer.analyze(imageOf(neatBoard()));
        Map<String, Double> blank =
                BoardImageAnalyzer.analyze(
                        imageOf(new BufferedImage(600, 400, BufferedImage.TYPE_INT_RGB)));

        assertTrue(neat.containsKey("score"));
        assertTrue(neat.get("score") > blank.get("score"));
        assertTrue(neat.get("score") > 50, "规整板书综合分应高于 50，实际：" + neat.get("score"));
        assertTrue(blank.get("score") < 40, "空白图综合分应偏低，实际：" + blank.get("score"));
        assertTrue(neat.get("alignScore") > blank.get("alignScore"));
    }

    @Test
    @DisplayName("无法解码的字节：返回空指标，由调用方跳过客观评分")
    void invalidBytesReturnEmpty() {
        assertTrue(BoardImageAnalyzer.analyze(new byte[] {1, 2, 3}).isEmpty());
        assertTrue(BoardImageAnalyzer.analyze(new byte[0]).isEmpty());
        assertTrue(BoardImageAnalyzer.analyze(null).isEmpty());
    }

    @Test
    @DisplayName("墨迹占比在合理区间：规整板书检出可见墨迹")
    void neatBoardHasInk() throws IOException {
        Map<String, Double> neat = BoardImageAnalyzer.analyze(imageOf(neatBoard()));
        assertTrue(neat.get("inkRatio") > 0.03, "墨迹占比过低：" + neat.get("inkRatio"));
        assertTrue(neat.get("inkRatio") < 0.40, "墨迹占比过高：" + neat.get("inkRatio"));
        assertEquals(5, neat.get("bands").intValue());
    }

    /** 白底 + 五条等距等高的黑色横条，模拟行距均匀的板书 */
    private BufferedImage neatBoard() {
        BufferedImage image = new BufferedImage(600, 400, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        try {
            graphics.setColor(Color.WHITE);
            graphics.fillRect(0, 0, 600, 400);
            graphics.setColor(Color.BLACK);
            for (int i = 0; i < 5; i++) {
                graphics.fillRect(60, 40 + i * 70, 480, 10);
            }
        } finally {
            graphics.dispose();
        }
        return image;
    }

    private byte[] imageOf(BufferedImage image) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        return out.toByteArray();
    }
}
