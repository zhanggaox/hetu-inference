package org.dromara.ai.domain;

import java.util.List;

/**
 * ModelCondition
 *
 * @author zhanggaoxue
 * @since 2025-09-17  14:36:05
 */
public interface ModelCondition {

    Integer getImgsz();

    Float getConf();

    Float getIou();

    Boolean getUseTrack();

    String getTracker();
}
