package com.krikbuzz.krikbuzz_live.match;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;

@Entity
@Table(name = "matches")
public class Match {

    @Id
    @Column(length = 30)
    private String id;

    @Column(nullable = false, length = 20)
    private String status = "live";

    @Column(name = "current_innings", nullable = false)
    private int currentInnings = 1;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    protected Match() {
    }

    public Match(String id) {
        this.id = id;
        this.createdAt = OffsetDateTime.now();
    }

    public String getId() {
        return id;
    }

    public String getStatus() {
        return status;
    }

    public int getCurrentInnings() {
        return currentInnings;
    }

    public void setCurrentInnings(int currentInnings) {
        this.currentInnings = currentInnings;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }
}
