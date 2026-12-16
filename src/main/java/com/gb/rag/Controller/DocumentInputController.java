package com.gb.rag.Controller;

import com.gb.rag.DTO.ResultRow;
import com.gb.rag.DTO.SearchResult;
import com.gb.rag.DocuParser.DocumentParser;
import com.gb.rag.DocuParser.ParserFactory;
import com.gb.rag.DocuSplit.DocumentSplit;
import com.gb.rag.DocuSplit.SplitFactory;
import com.gb.rag.Enum.EmbedResult;
import com.gb.rag.Enum.FileType;
import com.gb.rag.Repository.KnowledgeStore;
import com.gb.rag.Service.ChunkFilter;
import com.gb.rag.Service.EmbeddingPipeline;
import com.gb.rag.Service.GetDocumentType;
import com.gb.rag.Service.rerank;
import com.gb.rag.util.HashUtil;
import com.gb.rag.util.JwtUtil;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/test01")
public class DocumentInputController {

    @Autowired
    ParserFactory parserFactory;

    @Autowired
    GetDocumentType getDocumentType;

    @Autowired
    SplitFactory splitFactory;

    @Autowired
    EmbeddingPipeline embeddingPipeline;

    @Autowired
    ChunkFilter chunkFilter;

    @Autowired
    KnowledgeStore knowledgeStore;

    @Autowired
    rerank rerank;

    @PostMapping("/input")
    public Map<String, Object> getDocumentParser(@RequestParam MultipartFile file) {
//        FileType type = FileTypeDetector.detect(file);  // Magic Bytes
//        DocumentParser parser = parserFactory.getParser(type);
//        ParseResult result = parser.parse(input, fileName);
        try {
            String fileName = file.getOriginalFilename();
            try (InputStream inputStream = file.getInputStream()) {
                //GetChunckAndEmbedding.RepoResult run = getChunckAndEmbedding.run(inputStream, file.getOriginalFilename());
                //return run;
                byte[] stream = file.getBytes();
                ByteArrayInputStream byteArrayInputStream = new ByteArrayInputStream(stream);
                DocumentParser parser = parserFactory.getParser(getDocumentType.getDocumentType(inputStream, fileName).type());
                Map<String, Object> document = parser.parse(byteArrayInputStream, fileName);
                return document;
            }
        } catch (IOException e) {
            throw new RuntimeException("读取上传文件失败", e);
        }
    }

    @PostMapping("/split")
    public List<String> getDocumentSplit(@RequestParam MultipartFile file) {
        try {
            String fileName = file.getOriginalFilename();
            try (InputStream inputStream = file.getInputStream()) {
//                byte[] stream=file.getBytes();
//                ByteArrayInputStream byteArrayInputStream = new ByteArrayInputStream(stream);
                GetDocumentType.ParsePara documentType = getDocumentType.getDocumentType(inputStream, fileName);
                FileType type = documentType.type();
                ByteArrayInputStream byteArrayInputStream = documentType.inputStream();

                DocumentParser parser = parserFactory.getParser(type);
                Map<String, Object> document = parser.parse(byteArrayInputStream, fileName);
                DocumentSplit.SplitResult split = splitFactory.getSplit(type).split(document);
                return split.chunks();
            }
        } catch (IOException e) {
            throw new RuntimeException("切分上传文件失败", e);
        }
    }

    @PostMapping("/split/result")
    public DocumentSplit.SplitResult getDocumentSplitResult(@RequestParam MultipartFile file) {
        try {
            String fileName = file.getOriginalFilename();
            try (InputStream inputStream = file.getInputStream()) {
//                byte[] stream=file.getBytes();
//                ByteArrayInputStream byteArrayInputStream = new ByteArrayInputStream(stream);
                GetDocumentType.ParsePara documentType = getDocumentType.getDocumentType(inputStream, fileName);
                FileType type = documentType.type();
                ByteArrayInputStream byteArrayInputStream = documentType.inputStream();

                DocumentParser parser = parserFactory.getParser(type);
                Map<String, Object> document = parser.parse(byteArrayInputStream, fileName);
                DocumentSplit.SplitResult split = splitFactory.getSplit(type).split(document);
                return split;
            }
        } catch (IOException e) {
            throw new RuntimeException("切分上传文件失败", e);
        }
    }

    @PostMapping(path = "/embedding")
    public List<EmbedResult> getBlockingQueue(@RequestParam MultipartFile file) {
        try {
            String fileName = file.getOriginalFilename();
            try (InputStream inputStream = file.getInputStream()) {
                GetDocumentType.ParsePara documentType = getDocumentType.getDocumentType(inputStream, fileName);
                FileType type = documentType.type();
                ByteArrayInputStream byteArrayInputStream = documentType.inputStream();

                DocumentParser parser = parserFactory.getParser(type);
                Map<String, Object> document = parser.parse(byteArrayInputStream, fileName);
                DocumentSplit.SplitResult split = splitFactory.getSplit(type).split(document);
                ChunkFilter.Filtered filtered = chunkFilter.filter(split.chunks(), split.pages(), split.paragraphN());

                return embeddingPipeline.process(filtered.chunks(), type);
            }
        } catch (Exception e) {
            throw new RuntimeException("embedded文件失败", e);
        }
    }


    @PostMapping("/vectorStore")
    public boolean vectorStore(@RequestParam MultipartFile file, @RequestParam Long userId) {
        try {
            String fileName = file.getOriginalFilename();
            if (fileName == null || fileName.isBlank()) {
                fileName = "document";
            }
            byte[] fileBytes = file.getBytes();
            GetDocumentType.ParsePara documentType = getDocumentType.getDocumentType(new ByteArrayInputStream(fileBytes), fileName);
            FileType type = documentType.type();
            ByteArrayInputStream byteArrayInputStream = documentType.inputStream();

            DocumentParser parser = parserFactory.getParser(type);
            Map<String, Object> document = parser.parse(byteArrayInputStream, fileName);
            DocumentSplit.SplitResult split = splitFactory.getSplit(type).split(document);
            ChunkFilter.Filtered filtered = chunkFilter.filter(split.chunks(), split.pages(), split.paragraphN());

            List<EmbedResult> results = embeddingPipeline.process(filtered.chunks(), type);
            String docName = fileName;
            int dot = fileName.lastIndexOf('.');
            if (dot > 0) {
                docName = fileName.substring(0, dot);
            }
            String docId = docName + "_" + HashUtil.shortSha256(fileBytes, 12);
            return knowledgeStore.saveDocument(userId, docId, type, results, filtered.pages(), filtered.paragraphN());
        } catch (Exception e) {
            throw new RuntimeException("embedded文件失败", e);
        }
    }

    @PostMapping("/login")
    public String login(@RequestParam Long userId,@RequestParam String userName){
        return JwtUtil.createToken(userId,userName);
    }


    @PostMapping("/reranker")
    public List<ResultRow> reranker(@RequestParam String input, @RequestParam String token) throws IOException {//token指的是jwt令牌
        //String Newquestion =rerank.requestion(input);
        String Newquestion=input;  //省钱
        List<SearchResult> fellback= null;
        try {
            fellback = rerank.get50(Newquestion,token);
        } catch (SQLException e) {
            throw new RuntimeException(e);
        }
        return rerank.rerank(fellback,Newquestion);
    }

    @PostMapping("/ragResult")
    public List<ResultRow> ragResult(@RequestParam(required = false) MultipartFile file, @RequestParam String input, @RequestParam String token) throws IOException {
        String newQuestion = rerank.requestion(input);
        List<SearchResult> fallback;
        try {
            fallback = rerank.get50(newQuestion, token);
        } catch (SQLException e) {
            throw new RuntimeException(e);
        }
        List<ResultRow> ranked = rerank.rerank(fallback, newQuestion);
        for (ResultRow row : ranked) {
            row.setFileName(row.getDocId());
        }
        return ranked;
    }
}