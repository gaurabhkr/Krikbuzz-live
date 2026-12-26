package com.krikbuzz.krikbuzz_live.chat;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import java.time.OffsetDateTime;

@Entity
@Table(name = "messages")
public class ChatMessage {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    @JsonProperty("userId")
    private Long userId;

    @Column(name = "match_id", nullable = false, length = 30)
    @JsonProperty("matchId")
    private String matchId;

    @Column(nullable = false, length = 500)
    private String text;

    @Column(nullable = false, length = 20)
    private String status = "approved";

    @Column(name = "created_at", nullable = false, updatable = false)
    @JsonProperty("createdAt")
    private OffsetDateTime createdAt;

    /** Display name resolved from users; not stored on the message row. */
    @Transient
    @JsonProperty("userName")
    private String userName;

    protected ChatMessage() {
    }

    public ChatMessage(Long userId, String matchId, String text) {
        this.userId = userId;
        this.matchId = matchId;
        this.text = text;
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

    public String getText() {
        return text;
    }

    public String getStatus() {
        return status;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    public String getUserName() {
        return userName;
    }

    public void setUserName(String userName) {
        this.userName = userName;
    }
}
