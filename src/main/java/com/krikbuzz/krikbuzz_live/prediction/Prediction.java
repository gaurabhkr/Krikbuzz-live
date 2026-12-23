package com.krikbuzz.krikbuzz_live.prediction;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;

@Entity
@Table(name = "predictions")
public class Prediction {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    @JsonProperty("userId")
    private Long userId;

    @Column(name = "match_id", nullable = false, length = 30)
    @JsonProperty("matchId")
    private String matchId;

    @Column(nullable = false)
    private int innings;

    @Column(nullable = false)
    private int over;

    @Column(nullable = false)
    private int bucket;

    @Column(nullable = false)
    private int points = 0;

    @Column(name = "created_at", nullable = false, updatable = false)
    @JsonProperty("createdAt")
    private OffsetDateTime createdAt;

    protected Prediction() {
    }

    public Prediction(Long userId, String matchId, int innings, int over, int bucket) {
        this.userId = userId;
        this.matchId = matchId;
        this.innings = innings;
        this.over = over;
        this.bucket = bucket;
        this.createdAt = OffsetDateTime.now();
    }

    public Long getId() {
        return id;
    }

    public Long getUserId() {
        return userId;
    }

    public String getMatchId() {
        return matchId;
    }

    public int getInnings() {
        return innings;
    }

    public int getOver() {
        return over;
    }

    public int getBucket() {
        return bucket;
    }

    public int getPoints() {
        return points;
    }

    public void setPoints(int points) {
        this.points = points;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }
}
