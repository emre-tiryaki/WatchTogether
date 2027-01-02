package com.watchtogether.repository;

import com.watchtogether.domain.Room;
import com.watchtogether.domain.RoomStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface RoomRepository extends JpaRepository<Room, Long> {

    Optional<Room> findByCode(String code);

    boolean existsByCode(String code);

    /** Whether the user is a member of the room with this code. */
    boolean existsByCodeAndMembersUserId(String code, long userId);

    interface RoomRow {
        String getCode();

        RoomStatus getStatus();

        Instant getCreatedAt();

        Long getResultMovieId();
    }

    interface MemberRow {
        String getCode();

        String getUsername();
    }

    /** The rooms of a user, newest first. Loads only the listed columns, not the members and decks. */
    @Query("""
            select r.code as code, r.status as status, r.createdAt as createdAt, r.resultMovieId as resultMovieId
            from RoomMember m join m.room r where m.user.id = :userId order by r.id desc""")
    List<RoomRow> findRowsByMember(long userId, Limit limit);

    @Query("""
            select m.room.code as code, m.user.username as username
            from RoomMember m where m.room.code in :codes order by m.joinedAt, m.id""")
    List<MemberRow> findMemberRows(Collection<String> codes);

    /** Locks the room row so concurrent joins/swipes in one room are serialized. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from Room r where r.code = :code")
    Optional<Room> findForUpdateByCode(String code);
}
