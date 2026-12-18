package com.watchtogether.repository;

import com.watchtogether.domain.Swipe;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface SwipeRepository extends JpaRepository<Swipe, Long> {

    List<Swipe> findByRoomId(Long roomId);

    List<Swipe> findByRoomIdAndUserId(Long roomId, Long userId);

    boolean existsByRoomIdAndUserIdAndMovieId(Long roomId, Long userId, Long movieId);
}
