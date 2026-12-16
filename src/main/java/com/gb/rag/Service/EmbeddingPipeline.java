package com.gb.rag.Service;

import com.gb.rag.DocuEmbedd.DocumentEmbedd;
import com.gb.rag.Enum.EmbedResult;
import com.gb.rag.Enum.FileType;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

@Slf4j
@Component
public class EmbeddingPipeline {

    private final DocumentEmbedd embedd;

    public EmbeddingPipeline(DocumentEmbedd embedd) {
        this.embedd = embedd;
    }

    public List<EmbedResult> process(List<String> texts, FileType fileType) throws InterruptedException {
        if (texts == null || texts.isEmpty()) {
            return List.of();
        }
        float[][] vectors = embedd.embedding(texts);
        if (vectors == null || vectors.length != texts.size()) {
            throw new IllegalStateException("embedding 返回数量不一致: texts=" + texts.size()
                    + ", vectors=" + (vectors == null ? 0 : vectors.length));
        }

        List<EmbedResult> results = new ArrayList<>(texts.size());
        for (int i = 0; i < texts.size(); i++) {
            float[] vec = vectors[i];
            if (vec == null || vec.length == 0) {
                throw new IllegalStateException("第 " + i + " 个 chunk 的向量为空");
            }
            results.add(new EmbedResult(texts.get(i), vec));
        }
        log.info("embedding 流水线完成: type={}, chunks={}, dim={}", fileType, results.size(), vectors[0].length);
        return results;
    }
}
