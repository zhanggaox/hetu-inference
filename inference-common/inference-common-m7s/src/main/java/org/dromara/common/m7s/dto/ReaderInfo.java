package org.dromara.common.m7s.dto;

import lombok.Data;

/**
 * ReaderInfo
 *
 * @author zhanggaoxue
 * @since 2025-10-14  15:58:46
 */
@Data
public class ReaderInfo {
    private int sequence;
    private int timestamp;
    private int delay;
    private int state;
}
