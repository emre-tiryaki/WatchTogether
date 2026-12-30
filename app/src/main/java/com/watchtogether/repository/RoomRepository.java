package com.watchtogether.repository;

import com.watchtogether.domain.Room;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.util.Optional;

public interface RoomRepository extends JpaRepository<Room, Long> {

    Optional<Room> findByCode(String code);

    boolean existsByCode(String code);

    /** Whether the user is a member of the room with this code. */
    boolean existsByCodeAndMembersUserId(String code, long userId);

    /** Locks the room row so concurrent joins/swipes in one room are serialized. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from Room r where r.code = :code")
    Optional<Room> findForUpdateByCode(String code);
}
