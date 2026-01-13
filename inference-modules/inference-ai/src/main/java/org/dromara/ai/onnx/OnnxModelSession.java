package org.dromara.ai.onnx;

import ai.onnxruntime.OrtException;
import ai.onnxruntime.OrtSession;
import lombok.Data;

/**
 * ONNX模型会话包装类
 *
 * @author zhanggaoxue
 * @since 2025-12-25
 */
@Data
public class OnnxModelSession {
    
    private final OrtSession session;
    private final String modelVersion;
    private final String inputName;
    private final String outputName;
    private final long[] inputShape;
    
    public OnnxModelSession(OrtSession session, String modelVersion, 
                           String inputName, String outputName, long[] inputShape) {
        this.session = session;
        this.modelVersion = modelVersion;
        this.inputName = inputName;
        this.outputName = outputName;
        this.inputShape = inputShape;
    }
    
    public void close() throws OrtException {
        if (session != null) {
            session.close();
        }
    }
}
