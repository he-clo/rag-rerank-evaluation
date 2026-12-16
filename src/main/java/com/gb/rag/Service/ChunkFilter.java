package com.gb.rag.Service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

@Component
@Slf4j
public class ChunkFilter {

    private static final Pattern INVISIBLE = Pattern.compile("[\\s\\u200B-\\u200D\\uFEFF]+");
    private static final Pattern PURE_NUMERIC = Pattern.compile("^[0-9０-９\\p{Punct}，。、；：！？（）［］【】《》“”‘’—…·]+$");
    private static final Pattern SENTENCE_END = Pattern.compile("。");
    private static final Pattern TOC_HEADING = Pattern.compile("^第[一二三四五六七八九十百零〇]+(部分|章)[：:]?.*");
    private static final Pattern NUMBERED_HEADING_LIST = Pattern.compile("^\\d+[.、].*\\d+[.、].*");

    @Value("${embedding.filter.enabled:true}")
    private boolean enabled;

    @Value("${embedding.filter.min-chars:20}")
    private int minChars;

    public Filtered filter(List<String> chunks, List<Integer> pages, List<Integer> paragraphN) {
        if (chunks == null || chunks.isEmpty()) {
            return new Filtered(
                    chunks == null ? List.of() : chunks,
                    pages == null ? List.of() : pages,
                    paragraphN == null ? List.of() : paragraphN,
                    0
            );
        }
        if (!enabled) {
            return new Filtered(
                    chunks,
                    pages == null ? List.of() : pages,
                    paragraphN == null ? List.of() : paragraphN,
                    0
            );
        }

        List<String> keptChunks = new ArrayList<>(chunks.size());
        List<Integer> keptPages = new ArrayList<>(chunks.size());
        List<Integer> keptParagraphs = new ArrayList<>(chunks.size());
        int removed = 0;

        for (int i = 0; i < chunks.size(); i++) {
            String chunk = chunks.get(i);
            if (isNoise(chunk)) {
                removed++;
                continue;
            }
            keptChunks.add(chunk);
            keptPages.add(pages != null && i < pages.size() ? pages.get(i) : null);
            keptParagraphs.add(paragraphN != null && i < paragraphN.size() ? paragraphN.get(i) : null);
        }

        log.info("chunk 过滤完成: 原始={}, 保留={}, 过滤={}", chunks.size(), keptChunks.size(), removed);
        return new Filtered(keptChunks, keptPages, keptParagraphs, removed);
    }

    public boolean isNoise(String text) {
        if (text == null) {
            return true;
        }
        String compact = INVISIBLE.matcher(text).replaceAll("");
        if (compact.isEmpty()) {
            return true;
        }
        if (PURE_NUMERIC.matcher(compact).matches()) {
            return true;
        }
        if (compact.contains("上一章") && compact.contains("下一章")) {
            return true;
        }
        boolean hasSentence = SENTENCE_END.matcher(compact).find();
        if (hasSentence) {
            return false;
        }
        if (compact.length() <= minChars) {
            return true;
        }
        if (TOC_HEADING.matcher(compact).matches() && compact.length() < 120) {
            return true;
        }
        return NUMBERED_HEADING_LIST.matcher(compact).matches() && compact.length() <= 80;
    }

    public record Filtered(
            List<String> chunks,
            List<Integer> pages,
            List<Integer> paragraphN,
            int removed
    ) {
    }
}
