package com.watchtogether.domain;

import jakarta.persistence.*;

import java.time.Instant;
import java.util.List;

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

    /** Copied from the movie, so that the taste of a user can be learned without asking the catalog. */
    @Convert(converter = GenreIdsConverter.class)
    @Column(name = "genre_ids", nullable = false, length = 200)
    private List<Integer> genreIds = List.of();

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    protected Swipe() {
    }

    public Swipe(Long roomId, Long userId, Long movieId, Choice choice, List<Integer> genreIds) {
        this.roomId = roomId;
        this.userId = userId;
        this.movieId = movieId;
        this.choice = choice;
        this.genreIds = List.copyOf(genreIds);
    }

    public Long getId() { return id; }
    public Long getRoomId() { return roomId; }
    public Long getUserId() { return userId; }
    public Long getMovieId() { return movieId; }
    public Choice getChoice() { return choice; }
    public List<Integer> getGenreIds() { return genreIds; }
    public Instant getCreatedAt() { return createdAt; }
}
