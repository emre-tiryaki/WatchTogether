package com.watchtogether.repository;

import com.watchtogether.domain.User;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface UserRepository extends JpaRepository<User, Long> {

    boolean existsByUsernameKey(String usernameKey);

    Optional<User> findByUsernameKey(String usernameKey);

    // Search the indexed username_key: a derived IgnoreCase query compares upper(username), which has no index.
    default boolean existsByUsernameIgnoreCase(String username) {
        return existsByUsernameKey(User.usernameKey(username));
    }

    default Optional<User> findByUsernameIgnoreCase(String username) {
        return findByUsernameKey(User.usernameKey(username));
    }
}
