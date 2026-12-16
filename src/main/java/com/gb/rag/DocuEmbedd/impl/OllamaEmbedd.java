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
@ConditionalOnProperty(name = "embedding.provider", havingValue = "ollama")
@Slf4j
public class OllamaEmbedd implements DocumentEmbedd {

    @Value("${ollama.base-url:http://192.168.0.101:11434}")
    private String baseUrl;

    @Value("${ollama.model.embed:bge-m3:latest}")
    private String embedModel;

    @Value("${ollama.batch-size:32}")
    private int requestBatchSize;

    private final RestTemplate restTemplate;

    public OllamaEmbedd(RestTemplate restTemplate) {
        this.restTemplate = restTemplate;
    }

    @Override
    public float[][] embedding(List<String> chunks) throws InterruptedException {
        if (chunks == null || chunks.isEmpty()) {
            return new float[0][];
        }

        int batchSize = Math.max(1, requestBatchSize);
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
                throw new IllegalStateException("Ollama embedding 返回数量不一致: texts=" + batch.size()
                        + ", vectors=" + batchVectors.size());
            }
            for (float[] vector : batchVectors) {
                if (vector.length == 0) {
                    throw new IllegalStateException("Ollama embedding 返回空向量");
                }
                if (expectedDim == -1) {
                    expectedDim = vector.length;
                } else if (vector.length != expectedDim) {
                    throw new IllegalStateException("Ollama embedding 向量维度不一致: expected=" + expectedDim
                            + ", actual=" + vector.length);
                }
                allVectors.add(vector);
            }
            log.debug("Ollama embedding 进度: {}/{}", end, chunks.size());
        }

        log.info("Ollama embedding 完成: chunks={}, dim={}, model={}, batchSize={}",
                chunks.size(), expectedDim, embedModel, batchSize);
        return allVectors.toArray(new float[0][]);
    }

    private List<float[]> embedBatch(List<String> batch) {
        String url = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) + "/api/embed"
                : baseUrl + "/api/embed";

        Map<String, Object> body = new HashMap<>();
        body.put("model", embedModel);
        body.put("input", batch);

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        HttpEntity<Map<String, Object>> entity = new HttpEntity<>(body, headers);

        try {
            ResponseEntity<Map> response = restTemplate.postForEntity(url, entity, Map.class);
            Map<?, ?> responseBody = response.getBody();
            if (!response.getStatusCode().is2xxSuccessful() || responseBody == null) {
                throw new IllegalStateException("Ollama embedding 返回空响应: " + response.getStatusCode());
            }

            Object rawVectors = responseBody.get("embeddings");
            if (!(rawVectors instanceof List<?> vectorList)) {
                throw new IllegalStateException("Ollama embedding 响应缺少 embeddings 字段");
            }

            List<float[]> result = new ArrayList<>(vectorList.size());
            for (Object item : vectorList) {
                if (!(item instanceof List<?> values)) {
                    throw new IllegalStateException("Ollama embedding embeddings 格式错误");
                }
                float[] vector = new float[values.size()];
                for (int i = 0; i < values.size(); i++) {
                    Object value = values.get(i);
                    if (!(value instanceof Number number)) {
                        throw new IllegalStateException("Ollama embedding 向量元素不是数字");
                    }
                    vector[i] = number.floatValue();
                }
                result.add(vector);
            }
            return result;
        } catch (RestClientException e) {
            log.error("Ollama embedding 调用失败, url={}, model={}, size={}", url, embedModel, batch.size(), e);
            throw new IllegalStateException("Ollama embedding 调用失败: " + e.getMessage(), e);
        }
    }

    @Override
    public boolean supports(FileType type) {
        return true;
    }
}
