package com.gb.rag.DocuParser.impl;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gb.rag.DocuParser.DocumentParser;
import com.gb.rag.Enum.FileType;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

@Component
@Slf4j
// 用PyMuPDF解析PDF，保留页码与自然段号；Java与Python通过JSON(stdout)交互
public class PDFParser implements DocumentParser {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Value("${pdf.python:python}")
    private String pythonExecutable;

    @Value("${pdf.script:classpath:static/pdfReader.py}")
    private String scriptLocation;

    @Value("${pdf.timeout-ms:120000}")
    private long timeoutMs;

    @Override
    public Map<String, Object> parse(InputStream input, String fileName) {
        try {
            byte[] fileContent = input.readAllBytes();
            String result = parseWithPython(FileType.PDF, fileContent, fileName);
            Map<String, Object> document = MAPPER.readValue(result, new TypeReference<Map<String, Object>>() {});
            if (!(document.get("chunks") instanceof List<?>)) {
                throw new IllegalStateException("Python 解析结果缺少 chunks 字段: " + fileName);
            }
            return document;
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new RuntimeException("PDF parse failed: " + fileName, e);
        }
    }

    public String parseWithPython(FileType type, byte[] fileContent, String fileName) {
        Path tempFile = null;
        try {
            Path script = resolveScript();
            tempFile = Files.createTempFile("upload_", ".pdf");
            Files.write(tempFile, fileContent);

            ProcessBuilder processBuilder = new ProcessBuilder(
                    pythonExecutable,
                    script.toString(),
                    type.name(),
                    tempFile.toString()
            );
            processBuilder.redirectErrorStream(false);
            processBuilder.environment().put("PYTHONIOENCODING", "utf-8");
            processBuilder.environment().put("PYTHONUTF8", "1");

            Process process;
            try {
                process = processBuilder.start();
            } catch (IOException e) {
                throw new RuntimeException("无法启动 Python 解释器: " + pythonExecutable
                        + "，请检查 pdf.python 配置或 PDF_PYTHON 环境变量", e);
            }

            CompletableFuture<byte[]> stdoutFuture = CompletableFuture.supplyAsync(() -> readAll(process.getInputStream()));
            CompletableFuture<byte[]> stderrFuture = CompletableFuture.supplyAsync(() -> readAll(process.getErrorStream()));

            boolean finished = process.waitFor(timeoutMs, TimeUnit.MILLISECONDS);
            if (!finished) {
                process.destroyForcibly();
                process.waitFor(5, TimeUnit.SECONDS);
                throw new RuntimeException("Python PDF 解析超时(" + timeoutMs + "ms): " + fileName);
            }

            byte[] stdout = stdoutFuture.join();
            byte[] stderr = stderrFuture.join();
            int exitCode = process.exitValue();
            String stderrText = new String(stderr, StandardCharsets.UTF_8).trim();
            if (exitCode != 0) {
                throw new RuntimeException("Python parser failed(exit=" + exitCode + "): " + stderrText);
            }
            if (!stderrText.isEmpty()) {
                log.warn("Python parser stderr: {}", stderrText);
            }
            return new String(stdout, StandardCharsets.UTF_8);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RuntimeException("Python PDF 解析被中断: " + fileName, e);
        } catch (IOException e) {
            throw new RuntimeException("Failed to call Python parser: " + fileName, e);
        } finally {
            if (tempFile != null) {
                try {
                    Files.deleteIfExists(tempFile);
                } catch (IOException e) {
                    log.warn("删除临时文件失败: {}", tempFile, e);
                }
            }
        }
    }

    private Path resolveScript() throws IOException {
        if (scriptLocation.startsWith("classpath:")) {
            String resourcePath = scriptLocation.substring("classpath:".length());
            ClassPathResource resource = new ClassPathResource(resourcePath);
            if (!resource.exists()) {
                throw new IllegalStateException("找不到 PDF 解析脚本: " + scriptLocation);
            }
            if (resource.isFile()) {
                return resource.getFile().toPath();
            }
            Path tempScript = Files.createTempFile("pdfReader-", ".py");
            try (InputStream in = resource.getInputStream()) {
                Files.copy(in, tempScript, StandardCopyOption.REPLACE_EXISTING);
            }
            tempScript.toFile().deleteOnExit();
            return tempScript;
        }
        Path path = Path.of(scriptLocation);
        if (!Files.exists(path)) {
            throw new IllegalStateException("找不到 PDF 解析脚本: " + scriptLocation);
        }
        return path;
    }

    private static byte[] readAll(InputStream stream) {
        try (InputStream in = stream; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            in.transferTo(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    public boolean supports(FileType type) {
        return type == FileType.PDF;
    }

    public List<Integer> getParagraphN(Map<String, Object> document) {
        List<Integer> paragraphid = new ArrayList<>();
        Object text = document.get("chunks");
        if (!(text instanceof List<?>)) {
            return List.of();
        }

        List<Map<String, Object>> chunks = ((List<?>) text)
                .stream()
                .filter(item -> item instanceof Map)
                .map(item -> (Map<String, Object>) item)
                .toList();

        for (Map<String, Object> chunk : chunks) {
            Integer id = (Integer) chunk.get("paragraphid");
            paragraphid.add(id);
        }

        return paragraphid;
    }

    public List<Integer> getPages(Map<String, Object> document) {
        List<Integer> page = new ArrayList<>();
        Object text = document.get("chunks");
        if (!(text instanceof List<?>)) {
            return List.of();
        }

        List<Map<String, Object>> chunks = ((List<?>) text)
                .stream()
                .filter(item -> item instanceof Map)
                .map(item -> (Map<String, Object>) item)
                .toList();

        for (Map<String, Object> chunk : chunks) {
            Integer pages = (Integer) chunk.get("page");
            page.add(pages);
        }

        return page;
    }
}
