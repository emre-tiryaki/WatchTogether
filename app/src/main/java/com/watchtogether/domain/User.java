package com.watchtogether.domain;

import jakarta.persistence.*;

import java.time.Instant;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

@Entity
@Table(name = "users")
public class User {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 20)
    private String username;

    /** Lower-case username, so the database rejects names that differ only in case. */
    @Column(name = "username_key", nullable = false, unique = true, length = 20)
    private String usernameKey;

    @Column(name = "password_hash", nullable = false, length = 100)
    private String passwordHash;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "user_genres", joinColumns = @JoinColumn(name = "user_id"))
    @Column(name = "genre_id")
    private Set<Integer> favoriteGenres = new HashSet<>();

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "user_liked_movies", joinColumns = @JoinColumn(name = "user_id"))
    @Column(name = "movie_id")
    private Set<Long> likedMovies = new HashSet<>();

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "user_watched_movies", joinColumns = @JoinColumn(name = "user_id"))
    @Column(name = "movie_id")
    private Set<Long> watchedMovies = new HashSet<>();

    protected User() {
    }

    public User(String username, String passwordHash) {
        this.username = username;
        this.usernameKey = usernameKey(username);
        this.passwordHash = passwordHash;
    }

    public static String usernameKey(String username) {
        return username.toLowerCase(Locale.ROOT);
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getUsername() { return username; }
    public String getPasswordHash() { return passwordHash; }
    public Instant getCreatedAt() { return createdAt; }
    public Set<Integer> getFavoriteGenres() { return favoriteGenres; }
    public Set<Long> getLikedMovies() { return likedMovies; }
    public Set<Long> getWatchedMovies() { return watchedMovies; }

    public void updateTaste(Set<Integer> genres, Set<Long> liked, Set<Long> watched) {
        favoriteGenres.clear();
        favoriteGenres.addAll(genres);
        likedMovies.clear();
        likedMovies.addAll(liked);
        watchedMovies.clear();
        watchedMovies.addAll(watched);
    }
}
