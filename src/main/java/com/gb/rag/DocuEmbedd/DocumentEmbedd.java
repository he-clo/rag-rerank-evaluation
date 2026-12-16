package com.gb.rag.DocuEmbedd;

import com.gb.rag.Enum.FileType;

import java.util.List;

public interface DocumentEmbedd {
    float[][] embedding(List<String> chunks) throws InterruptedException;
    boolean supports(FileType type);
}