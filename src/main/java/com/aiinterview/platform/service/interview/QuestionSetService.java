package com.aiinterview.platform.service.interview;

import com.aiinterview.platform.model.dto.PendingSet;
import com.aiinterview.platform.model.dto.SetGenerationContext;

public interface QuestionSetService {

    /**
     * Sinh một bộ câu hỏi mới: chọn subtopic đích, gọi AI, dựng set + câu (kèm content_key,
     * fingerprint, archetype) nhưng KHÔNG persist và KHÔNG mở transaction.
     *
     * <p>Lý do: gọi AI mất 3–10s; bọc cả đoạn chờ AI trong transaction sẽ giữ một connection
     * của pool suốt thời gian đó và chặn các request khác (spec §7.2).</p>
     */
    PendingSet generate(SetGenerationContext ctx);
}
