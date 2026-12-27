package com.krikbuzz.krikbuzz_live.match;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import java.time.OffsetDateTime;

@Entity
@Table(name = "balls")
public class Ball {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "match_id", nullable = false, length = 30)
    @JsonProperty("matchId")
    private String matchId;

    @Column(nullable = false)
    private int seq;

    @Column(nullable = false)
    private int innings;

    @Column(nullable = false)
    private int over;

    @Column(name = "ball_in_over", nullable = false)
    @JsonProperty("ballInOver")
    private int ballInOver;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private BallType type;

    @Column(name = "runs_off_bat", nullable = false)
    @JsonProperty("runsOffBat")
    private int runsOffBat;

    @Column(nullable = false)
    private int extras;

    @Column(name = "total_runs", nullable = false)
    @JsonProperty("totalRuns")
    private int totalRuns;

    @Column(nullable = false)
    private boolean wicket;

    @Enumerated(EnumType.STRING)
    @Column(name = "wicket_type", length = 20)
    @JsonProperty("wicketType")
    private WicketType wicketType;

    @Column(length = 60)
    private String batter;

    @Column(length = 60)
    private String bowler;

    /** Optional milestone raised by this ball (FIFTY / CENTURY / 3-wicket haul). */
    @Column(length = 160)
    private String milestone;

    @Column(name = "created_at", nullable = false, updatable = false)
    @JsonProperty("createdAt")
    private OffsetDateTime createdAt;

    /** Not persisted; populated at delivery time by the AI layer. */
    @Transient
    private String commentary;

    protected Ball() {
    }

    public Ball(String matchId, int seq, int innings, int over, int ballInOver, BallType type,
                int runsOffBat, int extras, int totalRuns, boolean wicket, WicketType wicketType,
                String batter, String bowler) {
        this.matchId = matchId;
        this.seq = seq;
        this.innings = innings;
        this.over = over;
        this.ballInOver = ballInOver;
        this.type = type;
        this.runsOffBat = runsOffBat;
        this.extras = extras;
        this.totalRuns = totalRuns;
        this.wicket = wicket;
        this.wicketType = wicketType;
        this.batter = batter;
        this.bowler = bowler;
        this.createdAt = OffsetDateTime.now();
    }

    public Long getId() {
        return id;
    }

    public String getMatchId() {
        return matchId;
    }

    public int getSeq() {
        return seq;
    }

    public int getInnings() {
        return innings;
    }

    public int getOver() {
        return over;
    }

    public int getBallInOver() {
        return ballInOver;
    }

    public BallType getType() {
        return type;
    }

    public int getRunsOffBat() {
        return runsOffBat;
    }

    public int getExtras() {
        return extras;
    }

    public int getTotalRuns() {
        return totalRuns;
    }

    public boolean isWicket() {
        return wicket;
    }

    public WicketType getWicketType() {
        return wicketType;
    }

    public String getBatter() {
        return batter;
    }

    public String getBowler() {
        return bowler;
    }

    public String getMilestone() {
        return milestone;
    }

    public void setMilestone(String milestone) {
        this.milestone = milestone;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    public String getCommentary() {
        return commentary;
    }

    public void setCommentary(String commentary) {
        this.commentary = commentary;
    }
}
