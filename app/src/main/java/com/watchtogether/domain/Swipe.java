package com.watchtogether.domain;

import jakarta.persistence.*;

import java.time.Instant;

@Entity
@Table(name = "swipes")
public class Swipe {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "room_id", nullable = false)
    private Long roomId;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "movie_id", nullable = false)
    private Long movieId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private Choice choice;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    protected Swipe() {
    }

    public Swipe(Long roomId, Long userId, Long movieId, Choice choice) {
        this.roomId = roomId;
        this.userId = userId;
        this.movieId = movieId;
        this.choice = choice;
    }

    public Long getId() { return id; }
    public Long getRoomId() { return roomId; }
    public Long getUserId() { return userId; }
    public Long getMovieId() { return movieId; }
    public Choice getChoice() { return choice; }
    public Instant getCreatedAt() { return createdAt; }
}
