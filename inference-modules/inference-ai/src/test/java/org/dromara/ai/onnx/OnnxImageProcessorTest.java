//package org.dromara.ai.onnx;
//
//import org.junit.jupiter.api.Test;
//import org.junit.jupiter.api.extension.ExtendWith;
//import org.mockito.InjectMocks;
//import org.mockito.Mock;
//import org.mockito.junit.jupiter.MockitoExtension;
//
//import java.io.ByteArrayOutputStream;
//import java.awt.image.BufferedImage;
//import javax.imageio.ImageIO;
//
//import static org.junit.jupiter.api.Assertions.*;
//import static org.mockito.ArgumentMatchers.any;
//import static org.mockito.ArgumentMatchers.anyLong;
//import static org.mockito.Mockito.*;
//
//@ExtendWith(MockitoExtension.class)
//class OnnxImageProcessorTest {
//
//    @Mock
//    private OnnxInferenceService onnxInferenceService;
//
//    @InjectMocks
//    private OnnxImageProcessor onnxImageProcessor;
//
//    @Test
//    void testProcessImageWithBoundingBoxes_Success() throws Exception {
//        // 准备测试数据
//        Long mvId = 1L;
//        byte[] imageData = createTestImageBytes();
//        String[] labels = {"person", "car", "bicycle"};
//
//        // 模拟推理服务返回结果
//        OnnxInferenceService.InferenceResult mockResult = mock(OnnxInferenceService.InferenceResult.class);
//        when(mockResult.getDetections()).thenReturn(java.util.Collections.emptyList());
//        when(onnxInferenceService.predictWithDetails(anyLong(), any(byte[].class))).thenReturn(mockResult);
//
//        // 执行测试
//        byte[] result = assertDoesNotThrow(() ->
//            onnxImageProcessor.processImageWithBoundingBoxes(mvId, imageData, labels)
//        );
//
//        // 验证结果
//        assertNotNull(result);
//        assertTrue(result.length > 0);
//    }
//
//    @Test
//    void testProcessImageWithBoundingBoxes_InferenceFailure() throws Exception {
//        // 准备测试数据
//        Long mvId = 1L;
//        byte[] imageData = createTestImageBytes();
//        String[] labels = {"person", "car", "bicycle"};
//
//        // 模拟推理服务抛出异常
//        when(onnxInferenceService.predictWithDetails(anyLong(), any(byte[].class))).thenThrow(new RuntimeException("Inference failed"));
//
//        // 执行测试，应该抛出异常
//        assertThrows(Exception.class, () ->
//            onnxImageProcessor.processImageWithBoundingBoxes(mvId, imageData, labels)
//        );
//    }
//
//    private byte[] createTestImageBytes() throws Exception {
//        // 创建一个简单的测试图像
//        BufferedImage image = new BufferedImage(100, 100, BufferedImage.TYPE_INT_RGB);
//        ByteArrayOutputStream baos = new ByteArrayOutputStream();
//        ImageIO.write(image, "jpg", baos);
//        return baos.toByteArray();
//    }
//}
