package com.gb.rag.util;

import ai.djl.huggingface.tokenizers.HuggingFaceTokenizer;
import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

public final class TokenizerUtil {

    private static final String[] TOKENIZER_FILES = {
            "tokenizer.json",
            "tokenizer_config.json",
            "special_tokens_map.json",
            "config.json"
    };

    private static volatile HuggingFaceTokenizer instance;

    private TokenizerUtil() {
    }

    public static HuggingFaceTokenizer get() {
        HuggingFaceTokenizer tokenizer = instance;
        if (tokenizer == null) {
            synchronized (TokenizerUtil.class) {
                tokenizer = instance;
                if (tokenizer == null) {
                    tokenizer = load();
                    instance = tokenizer;
                }
            }
        }
        return tokenizer;
    }

    private static HuggingFaceTokenizer load() {
        try {
            ClassPathResource dir = new ClassPathResource("tokenizer");
            Path tokenizerPath;
            if (dir.exists() && dir.isFile()) {
                tokenizerPath = dir.getFile().toPath();
            } else {
                tokenizerPath = extractResources();
            }
            return HuggingFaceTokenizer.newInstance(tokenizerPath);
        } catch (IOException e) {
            throw new RuntimeException("初始化 HuggingFaceTokenizer 失败", e);
        }
    }

    private static Path extractResources() throws IOException {
        Path tempDir = Files.createTempDirectory("rag-tokenizer-");
        tempDir.toFile().deleteOnExit();
        for (String file : TOKENIZER_FILES) {
            ClassPathResource resource = new ClassPathResource("tokenizer/" + file);
            if (!resource.exists()) {
                throw new IOException("缺少 tokenizer 资源: tokenizer/" + file);
            }
            Path target = tempDir.resolve(file);
            try (InputStream in = resource.getInputStream()) {
                Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
            }
            target.toFile().deleteOnExit();
        }
        return tempDir;
    }
}
