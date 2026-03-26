package org.dromara.qwen.example;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.dromara.ai.domain.vo.AnalysisResultVo;
import org.dromara.qwen.QWenClient;
import org.dromara.qwen.model.request.ChatCompletionRequest;
import org.dromara.qwen.model.request.ContentPart;
import org.dromara.qwen.model.request.Message;
import org.dromara.qwen.model.response.ChatCompletionResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * 目标检测示例（返回 AnalysisResultVo）
 *
 * @author zhanggaoxue
 * @since 2026-02-03
 */
public class ObjectDetectionExample {

    private static final Logger log = LoggerFactory.getLogger(ObjectDetectionExample.class);
    private static final ObjectMapper jsonMapper = new ObjectMapper();

    public static void main(String[] args) {
        // 1. 初始化客户端
        String baseUrl = "http://192.168.1.253:8000";
        try (QWenClient client = QWenClient.create(baseUrl)) {

            // 2. 准备请求数据
            String imageUrl = "http://192.168.1.223:9000/infer-input/134c51a1411e6c12784af08bb16b3d20.jpeg"; // 替换为实际图片
            String prompt = "请检测图片中的所有人员。仅返回如下 JSON 格式的对象，包含一个 \"data\" 键，值为对象数组：\n" +
                    "{\n" +
                    "  \"data\": [\n" +
                    "    {\"className\": \"person\", \"confidence\": 0.95, \"box\": [ymin, xmin, ymax, xmax]}\n" +
                    "  ]\n" +
                    "}\n" +
                    "注意：1. 仅检测 distinct (不同) 的人员，避免输出大量重叠或几乎相同的框。\n" +
                    "2. 字段名严格使用 className, box 为 [ymin, xmin, ymax, xmax] 归一化坐标。";

            // 3. 构造请求
            Message userMessage = Message.builder()
                    .role("user")
                    .content(Arrays.asList(
                            ContentPart.imageUrl(imageUrl),
                            ContentPart.text(prompt)
                    ))
                    .build();

            ChatCompletionRequest request = ChatCompletionRequest.builder()
                    .model("Qwen2-VL-7B-Instruct")
                    .messages(Collections.singletonList(userMessage))
                    .temperature(0.01) // 进一步降低随机性，减少幻觉
                    .repetitionPenalty(1.2) // 提高惩罚力度，防止模型陷入平移重复的死循环
                    .responseFormat(ChatCompletionRequest.ResponseFormat.builder().type("json_object").build())
                    .maxTokens(4096) // 适当增加上限以防图片中人真的很多
                    .build();

            // 4. 发送请求
            log.info("Sending detection request...");
            ChatCompletionResponse response = client.completion().chatCompletion(request);
            String responseContent = response.getContent();
            log.info("Raw Response: {}", responseContent);

            // 5. 解析结果为 AnalysisResultVo
            AnalysisResultVo analysisResult = parseResponseToVo(responseContent, imageUrl);

            // 6. 输出结果
            log.info("Analysis Result: {}", jsonMapper.writerWithDefaultPrettyPrinter().writeValueAsString(analysisResult));

            if (!analysisResult.getBoxes().isEmpty()) {
                // 根据imageUrl使用okHttp下载image转为byte[]
                byte[] imageBytes = downloadImageAsBytes(imageUrl);
                String outputPath = saveResultImage(imageBytes, analysisResult);
                log.info("结果图片已保存: {}", outputPath);
            }

        } catch (Exception e) {
            log.error("Detection failed", e);
        }
    }

    private static byte[] downloadImageAsBytes(String imageUrl) throws Exception {
        okhttp3.OkHttpClient client = new okhttp3.OkHttpClient();
        okhttp3.Request request = new okhttp3.Request.Builder()
            .url(imageUrl)
            .build();

        try (okhttp3.Response response = client.newCall(request).execute()) {
            if (!response.isSuccessful()) {
                throw new RuntimeException("下载图片失败: " + response.code() + " " + response.message());
            }
            return response.body().bytes();
        }
    }

    private static String saveResultImage(byte[] originalImageBytes, AnalysisResultVo onnxResult) throws Exception {
        BufferedImage image = ImageIO.read(new ByteArrayInputStream(originalImageBytes));
        Graphics2D g2d = image.createGraphics();
        g2d.setStroke(new BasicStroke(2));

        // 绘制检测框
        onnxResult.getBoxes().forEach(box -> {
            g2d.setColor(Color.RED);
            int x = Math.round(box.getX1());
            int y = Math.round(box.getY1());
            int w = Math.round(box.getX2() - box.getX1());
            int h = Math.round(box.getY2() - box.getY1());
            g2d.drawRect(x, y, w, h);

            // 绘制标签
            String label = String.format("%s_%s_%.2f", box.getClassId(), box.getClassName(),box.getConfidence());
            g2d.setColor(Color.YELLOW);
            g2d.setFont(new Font("Arial", Font.BOLD, 12));
            g2d.drawString(label, x, y - 5);
        });

        g2d.dispose();

        // 保存到临时目录
        String outputDir ="F:\\testaictrl\\image\\inference_debug";
        new File(outputDir).mkdirs();
        String outputPath = outputDir + File.separator + "result_" + System.currentTimeMillis() + ".jpg";
        ImageIO.write(image, "jpg", new File(outputPath));

        return outputPath;
    }

    private static AnalysisResultVo parseResponseToVo(String jsonContent, String imageUrl) {
        AnalysisResultVo result = new AnalysisResultVo();
        result.setImageSize(new AnalysisResultVo.ImageSize()); // 实际大小通常需要下载图片获取，这里略过
        result.setTimestamp(System.currentTimeMillis());

        // 简单的清洗：去掉可能的 markdown 代码块标记
        String cleanJson = jsonContent.trim();
        if (cleanJson.startsWith("```")) {
            cleanJson = cleanJson.replaceAll("^```[a-z]*\\n?", "").replaceAll("\\n?```$", "").trim();
        }

        List<AnalysisResultVo.BBox> bBoxes = new ArrayList<>();

        try {
            JsonNode rootNode = jsonMapper.readTree(cleanJson);
            JsonNode dataNode = rootNode;

            // 如果根是对象，尝试查找包含列表的常见键
            if (rootNode.isObject()) {
                if (rootNode.has("objects")) {
                    dataNode = rootNode.get("objects");
                } else if (rootNode.has("results")) {
                    dataNode = rootNode.get("results");
                } else if (rootNode.has("data")) {
                    dataNode = rootNode.get("data");
                }
            }

            if (dataNode.isArray()) {
                for (JsonNode node : dataNode) {
                    AnalysisResultVo.BBox bbox = new AnalysisResultVo.BBox();

                    // 解析基本信息 (兼容 className 和 classname)
                    if (node.has("className")) {
                        bbox.setClassName(node.get("className").asText());
                    } else if (node.has("classname")) {
                        bbox.setClassName(node.get("classname").asText());
                    }

                    if (node.has("confidence")) {
                        bbox.setConfidence((float) node.get("confidence").asDouble());
                    }

                    // 解析坐标 [ymin, xmin, ymax, xmax] -> x1, y1, x2, y2
                    if (node.has("box") && node.get("box").isArray()) {
                        JsonNode boxNode = node.get("box");
                        if (boxNode.size() >= 4) {
                            float ymin = (float) boxNode.get(0).asDouble();
                            float xmin = (float) boxNode.get(1).asDouble();
                            float ymax = (float) boxNode.get(2).asDouble();
                            float xmax = (float) boxNode.get(3).asDouble();

                            bbox.setX1(xmin);
                            bbox.setY1(ymin);
                            bbox.setX2(xmax);
                            bbox.setY2(ymax);
                        }
                    }
                    bBoxes.add(bbox);
                }
            }
        } catch (JsonProcessingException e) {
            log.error("Failed to parse JSON content: {}", cleanJson, e);
        }

        result.setBoxes(bBoxes);
        return result;
    }
}
