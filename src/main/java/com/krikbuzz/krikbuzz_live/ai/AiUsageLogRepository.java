package com.krikbuzz.krikbuzz_live.ai;

import java.time.OffsetDateTime;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AiUsageLogRepository extends JpaRepository<AiUsageLog, Long> {

    long countByCreatedAtAfter(OffsetDateTime since);
}
