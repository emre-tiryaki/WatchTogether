package com.watchtogether.domain;

import jakarta.persistence.*;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

@Entity
@Table(name = "rooms")
public class Room {

    public static final int MAX_MEMBERS = 8;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 6)
    private String code;

    @ManyToOne(optional = false, fetch = FetchType.EAGER)
    @JoinColumn(name = "host_id")
    private User host;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private RoomStatus status = RoomStatus.LOBBY;

    @Column(name = "result_movie_id")
    private Long resultMovieId;

    @Column(nullable = false)
    private boolean unanimous;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    /** Grows with every change that members see, so that clients can tell an old view from a new one. */
    @Column(nullable = false)
    private long revision;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "room_deck", joinColumns = @JoinColumn(name = "room_id"))
    @OrderColumn(name = "deck_order")
    @Column(name = "movie_id")
    private List<Long> deck = new ArrayList<>();

    @OneToMany(mappedBy = "room", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.EAGER)
    @OrderBy("joinedAt ASC")
    private List<RoomMember> members = new ArrayList<>();

    protected Room() {
    }

    public Room(String code, User host) {
        this.code = code;
        this.host = host;
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getCode() { return code; }
    public User getHost() { return host; }
    public RoomStatus getStatus() { return status; }
    public void setStatus(RoomStatus status) { this.status = status; }
    public Long getResultMovieId() { return resultMovieId; }
    public boolean isUnanimous() { return unanimous; }
    public Instant getCreatedAt() { return createdAt; }
    public List<Long> getDeck() { return deck; }
    public List<RoomMember> getMembers() { return members; }

    public long getRevision() { return revision; }
    public void nextRevision() { revision++; }
    public void setHost(User host) { this.host = host; }

    public void setResult(Long movieId, boolean unanimous) {
        this.resultMovieId = movieId;
        this.unanimous = unanimous;
    }

    public boolean isHost(User user) {
        return host.getId().equals(user.getId());
    }

    public Optional<RoomMember> findMember(long userId) {
        return members.stream().filter(m -> m.getUser().getId() == userId).findFirst();
    }

    public Optional<RoomMember> findMember(String username) {
        return members.stream().filter(m -> m.getUser().getUsername().equalsIgnoreCase(username)).findFirst();
    }

    public RoomMember addMember(User user) {
        RoomMember member = new RoomMember(this, user);
        members.add(member);
        return member;
    }
}
