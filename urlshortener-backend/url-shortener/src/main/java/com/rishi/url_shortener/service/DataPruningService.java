package com.rishi.url_shortener.service;

import com.rishi.url_shortener.repository.ClickEventRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

@Service
public class DataPruningService {

    private static final Logger logger = LoggerFactory.getLogger(DataPruningService.class);
    
    private final ClickEventRepository clickEventRepository;
    
    @Value("${app.analytics.retention-days:30}")
    private int retentionDays;

    public DataPruningService(ClickEventRepository clickEventRepository) {
        this.clickEventRepository = clickEventRepository;
    }

    /**
     * Runs daily at 2:00 AM server time.
     * Deletes ClickEvent records older than the configured retention period.
     * This acts as the PostgreSQL equivalent to MongoDB's TTL index.
     */
    @Scheduled(cron = "0 0 2 * * ?")
    @Transactional
    public void pruneOldClickEvents() {
        if (retentionDays <= 0) {
            logger.info("Data pruning disabled (retention-days <= 0)");
            return;
        }

        Instant cutoffDate = Instant.now().minus(retentionDays, ChronoUnit.DAYS);
        logger.info("Starting scheduled data pruning. Deleting ClickEvents older than: {}", cutoffDate);
        
        try {
            int deletedCount = clickEventRepository.deleteByTimestampBefore(cutoffDate);
            logger.info("Successfully pruned {} old ClickEvents", deletedCount);
        } catch (Exception e) {
            logger.error("Failed to prune old ClickEvents", e);
        }
    }
}
