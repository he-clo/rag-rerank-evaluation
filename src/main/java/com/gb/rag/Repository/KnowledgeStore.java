package com.gb.rag.Repository;

import com.gb.rag.Enum.EmbedResult;
import com.gb.rag.Enum.FileType;
import org.postgresql.util.PGobject;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Repository;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.util.List;

@Repository
public class KnowledgeStore {

    private static final int INSERT_BATCH_SIZE = 100;

    @Autowired
    private DataSource dataSource;

    public boolean saveDocument(Long userId, String docId, FileType docType,
                                List<EmbedResult> results,
                                List<Integer> pages,
                                List<Integer> paragraphN) throws SQLException {
        if (results == null || results.isEmpty()) {
            return false;
        }
        String table = tableName(userId);
        ensureSchema(table);

        String insertSql = String.format("""
                INSERT INTO %s (doc_id, doc_type, chunk_index, content, embedding, page, para_n)
                VALUES (?, ?, ?, ?, ?::vector, ?, ?)
                ON CONFLICT (doc_id, chunk_index) DO UPDATE SET
                    doc_type = EXCLUDED.doc_type,
                    content = EXCLUDED.content,
                    embedding = EXCLUDED.embedding,
                    page = EXCLUDED.page,
                    para_n = EXCLUDED.para_n
                """, table);

        try (Connection conn = dataSource.getConnection()) {
            boolean oldAutoCommit = conn.getAutoCommit();
            conn.setAutoCommit(false);
            try (PreparedStatement ps = conn.prepareStatement(insertSql)) {
                int pending = 0;
                for (int i = 0; i < results.size(); i++) {
                    EmbedResult result = results.get(i);
                    ps.setString(1, docId);
                    ps.setString(2, docType.name());
                    ps.setInt(3, i);
                    ps.setString(4, result.getText());

                    PGobject vector = new PGobject();
                    vector.setType("vector");
                    vector.setValue(toPgVector(result.getVector()));
                    ps.setObject(5, vector);

                    Integer page = pages != null && i < pages.size() ? pages.get(i) : null;
                    if (page == null) {
                        ps.setNull(6, Types.INTEGER);
                    } else {
                        ps.setInt(6, page);
                    }
                    Integer para = paragraphN != null && i < paragraphN.size() ? paragraphN.get(i) : null;
                    if (para == null) {
                        ps.setNull(7, Types.INTEGER);
                    } else {
                        ps.setInt(7, para);
                    }

                    ps.addBatch();
                    if (++pending >= INSERT_BATCH_SIZE) {
                        ps.executeBatch();
                        pending = 0;
                    }
                }
                if (pending > 0) {
                    ps.executeBatch();
                }
                conn.commit();
                return true;
            } catch (SQLException e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(oldAutoCommit);
            }
        }
    }

    private void ensureSchema(String table) throws SQLException {
        try (Connection conn = dataSource.getConnection();
             Statement st = conn.createStatement()) {
            st.execute("CREATE EXTENSION IF NOT EXISTS vector");
            st.execute(String.format("""
                    CREATE TABLE IF NOT EXISTS %s (
                        id          BIGSERIAL PRIMARY KEY,
                        doc_id      VARCHAR(255) NOT NULL,
                        doc_type    VARCHAR(100) NOT NULL,
                        chunk_index INT          NOT NULL,
                        content     TEXT         NOT NULL,
                        embedding   vector(1024),
                        page        INT,
                        para_n      INT,
                        created_at  TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
                    )
                    """, table));
            st.execute(String.format("ALTER TABLE %s ADD COLUMN IF NOT EXISTS page INT", table));
            st.execute(String.format("ALTER TABLE %s ADD COLUMN IF NOT EXISTS para_n INT", table));
            st.execute(String.format("""
                    CREATE UNIQUE INDEX IF NOT EXISTS idx_%1$s_chunk
                    ON %1$s(doc_id, chunk_index)
                    """, table));
            st.execute(String.format("""
                    CREATE INDEX IF NOT EXISTS idx_%1$s_embedding_hnsw
                    ON %1$s USING hnsw (embedding vector_cosine_ops)
                    WITH (m = 16, ef_construction = 64)
                    """, table));
        }
    }

    private String toPgVector(float[] vector) {
        if (vector == null || vector.length == 0) {
            throw new IllegalArgumentException("向量为空，无法写入 pgvector");
        }
        StringBuilder sb = new StringBuilder(vector.length * 10);
        sb.append('[');
        for (int i = 0; i < vector.length; i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(vector[i]);
        }
        return sb.append(']').toString();
    }

    public String tableName(Long docId) {
        if (docId == null) {
            throw new IllegalArgumentException("userId 不能为空");
        }
        return "kb_tenant_" + docId;
    }
}
