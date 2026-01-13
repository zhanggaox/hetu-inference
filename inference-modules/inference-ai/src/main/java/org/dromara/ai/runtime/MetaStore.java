package org.dromara.ai.runtime;

import lombok.extern.slf4j.Slf4j;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 元数据存储 - 替代Redis的本地高速缓存
 * 存储AI检测结果的bbox元数据，供推流端快速查询
 *
 * @author zhanggaoxue
 * @since 2025-12-30
 */
@Slf4j
public class MetaStore {
    
    private final Map<Long, DetectionMeta> metaMap = new ConcurrentHashMap<>(256);
    private final AtomicLong puts = new AtomicLong(0);
    private final AtomicLong gets = new AtomicLong(0);
    private final AtomicLong hits = new AtomicLong(0);
    
    /**
     * 存储元数据
     */
    public void put(DetectionMeta meta) {
        metaMap.put(meta.getFrameId(), meta);
        puts.incrementAndGet();
    }
    
    /**
     * 获取元数据
     */
    public DetectionMeta get(long frameId) {
        gets.incrementAndGet();
        DetectionMeta meta = metaMap.get(frameId);
        if (meta != null) {
            hits.incrementAndGet();
        }
        return meta;
    }
    
    /**
     * 移除元数据（推流完成后）
     */
    public void remove(long frameId) {
        metaMap.remove(frameId);
    }
    
    /**
     * 清理过期元数据（默认TTL 500ms）
     */
    public void cleanupExpired(long ttlMs) {
        long now = System.currentTimeMillis();
        AtomicInteger removed = new AtomicInteger(0);
        
        metaMap.entrySet().removeIf(entry -> {
            DetectionMeta meta = entry.getValue();
            if (meta.isExpired(ttlMs)) {
                removed.incrementAndGet();
                return true;
            }
            return false;
        });
        
        if (removed.get() > 0) {
            log.debug("MetaStore清理过期元数据: 清理数量={}, 剩余={}", removed.get(), metaMap.size());
        }
    }
    
    /**
     * 获取最近的元数据（用于框保持策略）
     */
    public DetectionMeta getLatest() {
        return metaMap.values().stream()
            .filter(meta -> meta.getBoxes() != null && !meta.getBoxes().isEmpty())
            .max((a, b) -> Long.compare(a.getCreateTime(), b.getCreateTime()))
            .orElse(null);
    }
    
    /**
     * 清空所有
     */
    public void clear() {
        metaMap.clear();
    }
    
    /**
     * 获取统计信息
     */
    public String getStats() {
        double hitRate = gets.get() > 0 ? (hits.get() * 100.0 / gets.get()) : 0;
        return String.format("存储=%d, 查询=%d, 命中=%d, 命中率=%.1f%%, 当前数量=%d",
            puts.get(), gets.get(), hits.get(), hitRate, metaMap.size());
    }
}
