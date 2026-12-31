package com.watchtogether.repository;

import com.watchtogether.domain.Swipe;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface SwipeRepository extends JpaRepository<Swipe, Long> {

    List<Swipe> findByRoomId(Long roomId);

    List<Swipe> findByRoomIdAndUserId(Long roomId, Long userId);

    /** The latest votes of the user in all other rooms, newest first. */
    List<Swipe> findTop200ByUserIdAndRoomIdNotOrderByIdDesc(Long userId, Long roomId);

    boolean existsByRoomIdAndUserIdAndMovieId(Long roomId, Long userId, Long movieId);
}
