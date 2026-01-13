//package org.dromara.ai.onnx;
//
//import org.junit.jupiter.api.Test;
//import org.junit.jupiter.api.extension.ExtendWith;
//import org.mockito.InjectMocks;
//import org.mockito.Mock;
//import org.mockito.junit.jupiter.MockitoExtension;
//import org.dromara.ai.domain.vo.ModelVersionVo;
//
//import java.io.ByteArrayOutputStream;
//import java.io.IOException;
//
//import static org.junit.jupiter.api.Assertions.*;
//import static org.mockito.ArgumentMatchers.any;
//import static org.mockito.Mockito.*;
//
//@ExtendWith(MockitoExtension.class)
//class OnnxInferenceServiceTest {
//
//    @Mock
//    private EnhancedOnnxModelManager modelManager;
//
//    @InjectMocks
//    private OnnxInferenceService onnxInferenceService;
//
//    @Test
//    void testPredictWithDetails_Success() throws Exception {
//        // 准备测试数据
//        Long mvId = 1L;
//        byte[] imageData = createTestImage();
//
//        // 模拟模型管理器行为
//        when(modelManager.isModelLoaded(mvId)).thenReturn(true);
//        when(modelManager.getModelVersion(mvId)).thenReturn(createTestModelVersionVo());
//
//        // 执行测试
//        OnnxInferenceService.InferenceResult result = onnxInferenceService.predictWithDetails(mvId, imageData);
//
//        // 验证结果
//        assertNotNull(result);
//        assertEquals(0, result.getDetections().size()); // 由于我们没有真正的模型，这里预期是空的
//        assertTrue(result.getInputSize() > 0);
//    }
//
//    @Test
//    void testPredictWithDetails_ModelNotLoaded() throws Exception {
//        // 准备测试数据
//        Long mvId = 1L;
//        byte[] imageData = createTestImage();
//
//        // 模拟模型未加载，但能获取模型版本信息
//        when(modelManager.isModelLoaded(mvId)).thenReturn(false);
//        when(modelManager.getModelVersion(mvId)).thenReturn(createTestModelVersionVo());
//
//        // 模拟加载模型
//        doNothing().when(modelManager).loadModel(any(ModelVersionVo.class));
//
//        // 执行测试
//        assertDoesNotThrow(() -> onnxInferenceService.predictWithDetails(mvId, imageData));
//    }
//
//    @Test
//    void testPredictWithDetails_ModelNotFound() throws Exception {
//        // 准备测试数据
//        Long mvId = 1L;
//        byte[] imageData = createTestImage();
//
//        // 模拟模型不存在
//        when(modelManager.isModelLoaded(mvId)).thenReturn(false);
//        when(modelManager.getModelVersion(mvId)).thenReturn(null);
//
//        // 执行测试，应该抛出异常
//        assertThrows(RuntimeException.class, () -> {
//            onnxInferenceService.predictWithDetails(mvId, imageData);
//        });
//    }
//
//    private byte[] createTestImage() throws IOException {
//        // 创建一个简单的测试图像（1x1像素的PNG）
//        ByteArrayOutputStream baos = new ByteArrayOutputStream();
//        // 这是一个简单的PNG图像的字节数组，实际测试时可能需要真实的图像
//        baos.write(new byte[]{(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A}); // PNG文件头
//        return baos.toByteArray();
//    }
//
//    private ModelVersionVo createTestModelVersionVo() {
//        ModelVersionVo modelVersion = new ModelVersionVo();
//        modelVersion.setMvId(1L);
//        modelVersion.setVersion("1.0");
//        modelVersion.setPath("/path/to/model.onnx");
//        modelVersion.setConf(0.5f);
//        return modelVersion;
//    }
//}
