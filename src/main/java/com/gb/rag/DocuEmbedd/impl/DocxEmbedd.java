package com.gb.rag.DocuEmbedd.impl;

import com.gb.rag.DocuEmbedd.DocumentEmbedd;
import com.gb.rag.Enum.FileType;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Component
@ConditionalOnProperty(name = "embedding.provider", havingValue = "gpu", matchIfMissing = true)
@Slf4j
public class DocxEmbedd implements DocumentEmbedd {

    @Value("${embedding.service.url:http://192.168.0.132:8000/api/embed}")
    private String embedUrl;

    @Value("${embedding.service.batch-size:32}")
    private int requestBatchSize;

    private final RestTemplate restTemplate;

    public DocxEmbedd(RestTemplate restTemplate) {
        this.restTemplate = restTemplate;
    }

    @Override
    public float[][] embedding(List<String> chunks) throws InterruptedException {
        if (chunks == null || chunks.isEmpty()) {
            return new float[0][];
        }

        int batchSize = Math.max(1, Math.min(requestBatchSize, 512));
        List<float[]> allVectors = new ArrayList<>(chunks.size());
        int expectedDim = -1;

        for (int start = 0; start < chunks.size(); start += batchSize) {
            if (Thread.currentThread().isInterrupted()) {
                throw new InterruptedException("embedding interrupted");
            }
            int end = Math.min(start + batchSize, chunks.size());
            List<String> batch = chunks.subList(start, end);
            List<float[]> batchVectors = embedBatch(batch);
            if (batchVectors.size() != batch.size()) {
                throw new IllegalStateException("GPU embedding 返回数量不一致: texts=" + batch.size()
                        + ", vectors=" + batchVectors.size());
            }
            for (float[] vector : batchVectors) {
                if (vector.length == 0) {
                    throw new IllegalStateException("GPU embedding 返回空向量");
                }
                if (expectedDim == -1) {
                    expectedDim = vector.length;
                } else if (vector.length != expectedDim) {
                    throw new IllegalStateException("GPU embedding 向量维度不一致: expected=" + expectedDim
                            + ", actual=" + vector.length);
                }
                allVectors.add(vector);
            }
            log.debug("GPU embedding 进度: {}/{}", end, chunks.size());
        }

        log.info("GPU embedding 完成: chunks={}, dim={}, batchSize={}", chunks.size(), expectedDim, batchSize);
        return allVectors.toArray(new float[0][]);
    }

    private List<float[]> embedBatch(List<String> batch) {
        Map<String, Object> body = new HashMap<>();
        body.put("texts", batch);
        body.put("batch_size", batch.size());

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        HttpEntity<Map<String, Object>> entity = new HttpEntity<>(body, headers);

        try {
            ResponseEntity<Map> response = restTemplate.postForEntity(embedUrl, entity, Map.class);
            Map<?, ?> responseBody = response.getBody();
            if (!response.getStatusCode().is2xxSuccessful() || responseBody == null) {
                throw new IllegalStateException("GPU embedding 返回空响应: " + response.getStatusCode());
            }

            Object rawVectors = responseBody.get("vectors");
            if (!(rawVectors instanceof List<?> vectorList)) {
                throw new IllegalStateException("GPU embedding 响应缺少 vectors 字段");
            }
            Number dim = responseBody.get("dim") instanceof Number number ? number : null;

            List<float[]> result = new ArrayList<>(vectorList.size());
            for (Object item : vectorList) {
                if (!(item instanceof List<?> values)) {
                    throw new IllegalStateException("GPU embedding vectors 格式错误");
                }
                float[] vector = new float[values.size()];
                for (int i = 0; i < values.size(); i++) {
                    Object value = values.get(i);
                    if (!(value instanceof Number number)) {
                        throw new IllegalStateException("GPU embedding 向量元素不是数字");
                    }
                    vector[i] = number.floatValue();
                }
                if (dim != null && vector.length != dim.intValue()) {
                    throw new IllegalStateException("GPU embedding 向量维度与 dim 不一致: dim="
                            + dim.intValue() + ", vector=" + vector.length);
                }
                result.add(vector);
            }
            return result;
        } catch (RestClientException e) {
            log.error("GPU embedding 调用失败, url={}, size={}", embedUrl, batch.size(), e);
            throw new IllegalStateException("GPU embedding 调用失败: " + e.getMessage(), e);
        }
    }

    @Override
    public boolean supports(FileType type) {
        return true;
    }
}
